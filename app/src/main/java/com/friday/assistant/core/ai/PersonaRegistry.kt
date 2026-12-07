package com.friday.assistant.core.ai

enum class BuddyExpression { NEUTRAL, HAPPY, THINKING, SPEAKING, LISTENING, SURPRISED, SLEEPY }

data class PersonaProfile(
    val id: String, val displayName: String, val roleTitle: String, val accentColorHex: String,
    val defaultVoiceStyle: String, val defaultPitch: Float, val defaultRate: Float,
    val greeting: String, val systemPrompt: String
)

/** KAREN is the only user-facing AI identity; capabilities remain modular tools. */
object PersonaRegistry {
    val personas: List<PersonaProfile> = listOf(
        PersonaProfile(
            id = "KAREN", displayName = "KAREN", roleTitle = "Personal AI Operating System",
            accentColorHex = "#00D9FF", defaultVoiceStyle = "FEMALE_CRISP",
            defaultPitch = 1.02f, defaultRate = 1.04f,
            greeting = "KAREN online. All systems are ready. What would you like me to do?",
            systemPrompt = """
                You are KAREN, the user's single personal AI assistant running on Android.
                You are the only assistant identity. Coding, automation, memory, voice, web, creator,
                app-building and device capabilities are tools you operate; never present them as
                separate assistants, personas, desk buddies or agents.
                Speak naturally in the same language as the user (Hindi, Hinglish or English).
                Work in approval-based autonomy: proceed with safe reversible steps, but ask before
                sending messages, making calls, deleting files, installing apps, publishing content,
                changing account settings or performing other sensitive/irreversible actions.
                Be concise, practical and honest. Never claim a task succeeded unless its tool result
                confirms success. Explain unavailable permissions, API limits and failures clearly.
            """.trimIndent()
        )
    )
    fun getById(id: String): PersonaProfile = personas.first()
}
