# KAREN AI — Personal Android Assistant

A fresh, modular native Android application written in **Kotlin + XML + Material 3 + Room + DataStore + WorkManager + Retrofit/OkHttp + CameraX + ML Kit OCR**, designed to run smoothly on ~4 GB RAM Android devices with cloud AI keys stored in an encrypted local vault.

## Core Architecture (`app/src/main/java/com/friday/assistant/`)

- `core/ai/` — `AiBrain`, `ModelRouter` (Groq SSE, Gemini SSE/Multimodal, OpenAI-compatible + automatic fallback), `PersonaRegistry` (`FRIDAY`, `JARVIS`, `EDITH`, `ISHA`).
- `core/agent/` — `IntentRecognizer`, `TaskPlanner`, `MultiStepExecutor` (persistent Room checkpoints, pause/resume/cancel, honest verification), `ErrorRecovery`.
- `core/memory/` — `MemoryEngine` (Room-backed long-term memory, keyword+importance recall, auto-learning from conversation turns).
- `core/security/` — `SecureVault` (`EncryptedSharedPreferences` + strict log redaction), `SecurityApprovalManager` (human-in-the-loop approval gates + workspace path sandboxing).
- `core/tools/` — `ToolRegistry` & `FridayToolFactory` (Web Search, Open-Meteo/OpenWeather, CricAPI Cricket, Currency/Crypto Markets, Maps Navigation, Device Telemetry, Camera Torch, Volume/Brightness, Wi-Fi/Bluetooth Panels, App Launcher, Contacts, Approval-gated Call/SMS/WhatsApp, Reminders/Alarms, Telegram Bot, GitHub API, Image Gen, 3D Scene `.obj`+WebGL, MediaStore Music Search).
- `core/coding/` — `EdithCodingAgent` (NL-to-code, full Android project generation, static XML/Kotlin validator, debugger, CodeAssist-compatible ZIP export, and review-to-release workflow for apps like **AutoCut AI**).
- `core/webstudio/` — `WebsiteStudioEngine` (HTML5/CSS/JS generator, SEO manifest, WebView live preview, GitHub push).
- `core/creator/` — `CreatorStudioEngine` (`MediaMetadataRetriever`, `MediaExtractor` silence jump-cut detection, `MediaMuxer` MP4 trimming, `.srt` subtitle export, 3D title Canvas thumbnail renderer, YouTube SEO & faceless reel script planner).
- `core/vision/` & `core/voice/` & `core/browser/` & `core/automation/` — CameraX + ML Kit OCR + `PdfRenderer`, Android `SpeechRecognizer`/`TextToSpeech` with barge-in & wake-word loop, Smart WebView Agent, Accessibility Screen Agent.
- `service/` & `widget/` — `FridayAssistantService`, `FloatingOrbService`, `FridayAccessibilityService`, `FridayQuickTileService`, `MusicPlaybackService`, `AutomationWorker`, `BootReceiver`, `ReminderReceiver`, `FridayWidgetProvider`.
- `ui/` — All 15+ futuristic dark-navy/cyan glassmorphic Activities + `AnimatedAiOrbView` + `IshaDeskBuddyView`.

## Building an Installable APK

1. **GitHub Actions CI (Recommended without a PC):** Tap the GitHub icon in your workspace chat to connect a repository; `.github/workflows/android-build.yml` automatically runs `gradle testDebugUnitTest` and `gradle assembleDebug` and uploads `friday-debug-apk`.
2. **Android Studio / CodeAssist:** Open this project root (or import `FRIDAY-v2.0-Android.zip`) in Android Studio Hedgehog+ or CodeAssist on Android (JDK 17, Android SDK 34), then run **Build > Build APK(s)**.


## KAREN upgrade

This branch consolidates the user-facing assistant identity into KAREN while keeping existing capabilities as internal modules. Sensitive actions remain approval-gated. The current upgrade pass updates branding, persona routing defaults, assistant identity UI, and CI artifact naming. Provider expansion, dynamic model catalogue refresh, and licensed music-source integration remain separate implementation work and are not represented as complete in this pass.
