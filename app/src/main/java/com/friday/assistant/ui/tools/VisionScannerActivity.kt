package com.friday.assistant.ui.tools

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.friday.assistant.databinding.ActivityVisionScannerBinding
import com.friday.assistant.ui.common.BaseFridayActivity
import kotlinx.coroutines.launch

class VisionScannerActivity : BaseFridayActivity() {

    private lateinit var binding: ActivityVisionScannerBinding
    private var imageCapture: ImageCapture? = null

    private val camPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCamera()
        else binding.visionResultText.text = "Camera permission denied. You can still pick an image from Gallery."
    }

    private val galleryPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val bmp = locator.visionEngine.loadBitmapFromUri(uri)
            if (bmp != null) analyzeBitmap(bmp)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityVisionScannerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            camPermLauncher.launch(Manifest.permission.CAMERA)
        }

        binding.btnCaptureAnalyze.setOnClickListener { captureAndAnalyze() }
        binding.btnPickGalleryImage.setOnClickListener { galleryPicker.launch("image/*") }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(binding.cameraPreviewView.surfaceProvider)
            }
            imageCapture = ImageCapture.Builder().build()
            runCatching {
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun captureAndAnalyze() {
        val cap = imageCapture ?: return
        binding.visionResultText.text = "Capturing frame..."
        cap.takePicture(ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val buffer = image.planes[0].buffer
                val bytes = ByteArray(buffer.remaining())
                buffer.get(bytes)
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                image.close()
                if (bmp != null) analyzeBitmap(bmp)
            }

            override fun onError(exception: ImageCaptureException) {
                binding.visionResultText.text = "Camera capture error: ${exception.message}"
            }
        })
    }

    private fun analyzeBitmap(bmp: Bitmap) {
        val q = binding.visionQuestionEdit.text.toString().trim()
        binding.visionResultText.text = "Running on-device OCR & Vision reasoning..."
        lifecycleScope.launch {
            val res = locator.visionEngine.analyzeBitmapWithQuestion(bmp, q)
            binding.visionResultText.text = res.fold(
                onSuccess = { "AI Vision:\n${it.aiExplanation}\n\nOCR Text:\n${it.extractedOcrText.ifBlank { "(none)" }}" },
                onFailure = { "Vision API unavailable (${it.message})." }
            )
        }
    }
}
