# ULTRON

Phone control app: bolo, ye app khud karta hai.

Screen dekhta hai (MediaProjection), Gemini se poochta hai "ab kahan tap karna hai",
aur AccessibilityService se tap karta hai. Android 10 (API 29) se upar chalta hai.

## APK kaise banti hai

Koi laptop nahi chahiye. GitHub khud build karta hai.

1. Repo ke **Actions** tab me jao
2. **Build APK** workflow kholo
3. Sabse naya run kholo
4. Neeche **Artifacts** me se `ultron-debug-apk` download karo (zip milega)
5. Zip kholo, `app-debug.apk` phone par install karo

Har `git push` par nayi APK ban jati hai. Build me ~4-5 minute lagte hain.

## Pehli baar setup (order mat badalna)

1. App kholo
2. **"1. Accessibility permission do"** → Settings me ULTRON screen control ON karo
3. **"2. Overlay permission do"** → Allow
4. **"3. Screen capture shuru karo"** → Android ka dialog aayega, "Start now" dabao
5. Gemini API key daalo (AI Studio se: https://aistudio.google.com/apikey)
6. **"Available models dekho"** dabao — jo list aaye, usme se ek naam Model field me daalo

Model ka naam yaad se mat likhna. Galat naam par pehli request 404 degi.

## Pehla test

Sabse simple command se shuru karo:

```
settings kholo
```

Kaam kare to phir:

```
whatsapp par 9999999999 ko Hlo where r u bro bhejo
```

## Ye kaise kaam karta hai

```
command (mic ya typing)
      |
      v
UltronAgent  --screenshot-->  Gemini  --{action, x, y}-->  tap
      ^                                                      |
      +------------------ naya screenshot -------------------+
```

Har step me ek screenshot jata hai aur ek action aata hai. Model coordinates
0..1000 ke box me deta hai, app unhe screen pixels me badalta hai.

## Files

| File | Kaam |
|---|---|
| `MainActivity.kt` | UI, permissions, mic, task chalana |
| `engine/UltronAgent.kt` | Loop: screenshot → decide → act |
| `engine/GeminiVision.kt` | Gemini API call + JSON parse |
| `engine/UltronCapture.kt` | MediaProjection screen capture |
| `engine/UltronAccessibilityService.kt` | Tap, type, swipe, app kholna |
| `engine/UltronCursorOverlay.kt` | Screen par cursor |
| `engine/Flows.kt` | Fixed flows (WhatsApp/Telegram) |
| `engine/Ultron.kt` | Step types + timing |

## Limits

- Har step = 1 screenshot + 1 API call. 12 step ka task ~30-40 second.
- Android 10 har session me screen capture ki permission maangta hai.
- `maxSteps` 12 hai. Bina cap ke model ghoomta rehta hai aur quota jalata hai.
- API key phone me plain SharedPreferences me hai. Sirf apne phone par rakho.
- Play Store par ye app nahi jayegi (accessibility + overlay). Sideload hi raasta hai.

## Build locally (agar laptop ho)

```bash
gradle :app:assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`
