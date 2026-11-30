# NexolaAI Jarvis module

Everything is automatic after the user enables the wake-word service. Wake-word microphone access is OFF by default for privacy.

| What | How it triggers |
|---|---|
| Orb appears | wake word "Nexula" or two firm phone shakes |
| Orb hides | a few seconds after the reply, or when you say "बस", "रुको", "thanks" |
| Avatar switch | by voice: "Ultron mode", "फ्राइडे बनो", "जारविस आओ" |
| Moods | battery, time of day and the AI reply mood tag |
| Boot-up | when the app starts and when the avatar changes |
| Orb reacts to your voice | SpeechRecognizer RMS callback |
| Weather, time, news, system check | voice commands |
| Battery low alert | Android ACTION_BATTERY_LOW |
| Display surface | lock screen: VoiceLockActivity; other apps/home: touch-through overlay; app: OrbView |

## Source files

Package: ai.nexola.jarvis
Folder: app/src/main/java/ai/nexola/jarvis/

Avatar.kt, OrbStateHolder.kt, OrbRenderer.kt, OrbView.kt, HoloCardLayer.kt, OrbOverlay.kt, LockScreen.kt, VoiceIntentRouter.kt, AutoMood.kt, ShakeDetector.kt, Online.kt, SystemCheck.kt, Lines.kt and JarvisController.kt.

The module's integration boundary is JarvisHost in JarvisController.kt. The app supplies speech output, AI requests, speech recognition and foreground-state detection.

## AndroidManifest.xml

Required permissions:
- RECORD_AUDIO
- INTERNET
- SYSTEM_ALERT_WINDOW
- USE_FULL_SCREEN_INTENT
- POST_NOTIFICATIONS
- FOREGROUND_SERVICE
- FOREGROUND_SERVICE_MICROPHONE
- ACCESS_COARSE_LOCATION (optional weather location)

Register ai.nexola.jarvis.VoiceLockActivity inside application with:
- exported=false
- showWhenLocked=true
- turnScreenOn=true
- excludeFromRecents=true
- launchMode=singleTask
- theme=@android:style/Theme.Translucent.NoTitleBar

The wake-word service must be a foreground service with android:foregroundServiceType="microphone".

## One-time permissions and device setup

- Display over other apps: open OrbOverlay.permissionIntent(context).
- Notifications are needed for the foreground wake-word service and lock-screen notification.
- Location is optional. Without it, weather uses Online.defaultLat and Online.defaultLon; set these coordinates to the user's city.
- Samsung: Settings > Apps > this app > Battery > Unrestricted.
- Android 14+: allow full-screen notifications for the app if lock-screen presentation is required.

## UI integration

Place OrbView above the app content (220dp square is a suitable starting size) and place HoloCardLayer above it, match_parent in both dimensions. The orb draws nothing while IDLE.

## Controller callbacks

- App/service start: jarvis.onAppStart()
- Wake word detected: jarvis.onWake()
- Final speech result: jarvis.onTranscript(text), using an empty string if nothing was heard.
- RecognitionListener.onRmsChanged(rms): jarvis.onMicLevel(rms)
- Service destroyed: jarvis.stop()

Do not open a second AudioRecord for mic level. Use onRmsChanged because two readers compete for the microphone.

## Important behavior notes

- Wake-word listening is user-controlled and OFF by default. Enable it explicitly before expecting the "Nexula" wake word to work.
- Android speech recognition providers may play their own start/end tones. The public SpeechRecognizer API cannot universally suppress provider-generated beeps.
- Ultron is only a speaking style; its personality prompt disallows threats or harmful content.
- Ultron's ALERT mood is a white-hot pulse because its base color is already red.
