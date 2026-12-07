package com.friday.assistant.ui.tools

import android.os.Bundle
import android.webkit.WebViewClient
import androidx.lifecycle.lifecycleScope
import com.friday.assistant.databinding.ActivitySmartBrowserBinding
import com.friday.assistant.ui.common.BaseFridayActivity
import kotlinx.coroutines.launch

class SmartBrowserActivity : BaseFridayActivity() {
    private lateinit var binding: ActivitySmartBrowserBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySmartBrowserBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.smartWebView.settings.javaScriptEnabled = true
        binding.smartWebView.webViewClient = WebViewClient()

        val initialUrl = intent.getStringExtra(EXTRA_URL) ?: "https://example.com"
        binding.browserUrlEdit.setText(initialUrl)
        binding.smartWebView.loadUrl(initialUrl)

        binding.btnBrowserGo.setOnClickListener {
            val raw = binding.browserUrlEdit.text.toString().trim()
            val url = if (raw.startsWith("http")) raw else "https://$raw"
            binding.smartWebView.loadUrl(url)
        }

        binding.btnBrowserSummarize.setOnClickListener {
            val url = binding.smartWebView.url ?: binding.browserUrlEdit.text.toString().trim()
            binding.browserAgentSummaryText.text = "AI Web Agent analyzing $url..."
            lifecycleScope.launch {
                val res = locator.browserAgent.fetchAndAnalyze(url)
                binding.browserAgentSummaryText.text = res.fold(
                    onSuccess = { "${it.title}\n\n${it.aiSummary}" },
                    onFailure = { "Web agent error: ${it.message}" }
                )
            }
        }
    }

    companion object {
        const val EXTRA_URL = "extra_url"
    }
}
