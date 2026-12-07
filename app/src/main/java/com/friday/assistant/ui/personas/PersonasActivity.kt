package com.friday.assistant.ui.personas

import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import com.friday.assistant.core.ai.BuddyExpression
import com.friday.assistant.core.ai.PersonaRegistry
import com.friday.assistant.databinding.ActivityPersonasBinding
import com.friday.assistant.ui.common.BaseFridayActivity
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class PersonasActivity : BaseFridayActivity() {
    private lateinit var binding: ActivityPersonasBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPersonasBinding.inflate(layoutInflater)
        setContentView(binding.root)

        lifecycleScope.launch {
            locator.preferences.settingsFlow.collectLatest { s ->
                val p = PersonaRegistry.getById(s.activePersonaId)
                binding.activePersonaSummaryText.text =
                    "Active Persona: ${p.displayName} — ${p.roleTitle}\nVoice: ${s.voiceStyle} (Pitch ${s.voicePitch}, Rate ${s.voiceRate})"
            }
        }

        binding.btnExprHappy.setOnClickListener { binding.ishaBuddyView.setExpression(BuddyExpression.HAPPY) }
        binding.btnExprThink.setOnClickListener { binding.ishaBuddyView.setExpression(BuddyExpression.THINKING) }
        binding.btnExprSurprised.setOnClickListener { binding.ishaBuddyView.setExpression(BuddyExpression.SURPRISED) }
        binding.btnExprSpeak.setOnClickListener {
            binding.ishaBuddyView.setExpression(BuddyExpression.SPEAKING)
            locator.voiceEngine.speak(PersonaRegistry.getById("ISHA").greeting)
        }

        binding.btnSelectFriday.setOnClickListener { activatePersona("KAREN") }
        binding.btnSelectJarvis.visibility = android.view.View.GONE
        binding.btnSelectEdith.visibility = android.view.View.GONE
        binding.btnSelectIsha.visibility = android.view.View.GONE
        binding.ishaBuddyView.visibility = android.view.View.GONE
        binding.btnExprHappy.visibility = android.view.View.GONE
        binding.btnExprThink.visibility = android.view.View.GONE
        binding.btnExprSurprised.visibility = android.view.View.GONE
        binding.btnExprSpeak.visibility = android.view.View.GONE
        binding.ishaGreetingText.text = "KAREN is your single assistant. All capabilities run through KAREN."
    }

    private fun activatePersona(id: String) {
        val p = PersonaRegistry.getById(id)
        lifecycleScope.launch {
            locator.preferences.updateSettings {
                it.copy(
                    activePersonaId = p.id,
                    voiceStyle = p.defaultVoiceStyle,
                    voicePitch = p.defaultPitch,
                    voiceRate = p.defaultRate
                )
            }
            binding.ishaGreetingText.text = p.greeting
            locator.voiceEngine.speak(p.greeting)
        }
    }
}
