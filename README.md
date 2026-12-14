# Screen Hindi

**Kisi bhi app ki screen ko ek tap me Hindi ya Hinglish me badlo.**
Photo aur design waisa ka waisa rehta hai — sirf English text badal jata hai.

*Turn any app's screen into Hindi or Hinglish with one tap. The picture and
design stay exactly the same — only the English text is replaced.*

## Kaise kaam karta hai / How it works

1. Screen par ek chhota sa gol **"हिं"** floating button rehta hai (ghaseet kar kahin bhi le jao).
2. Button dabate hi app screenshot leta hai.
3. OCR (ML Kit, offline) screen ka English text uski jagah ke saath padhta hai.
4. Text Hindi me translate hota hai (ML Kit Translate, offline model).
5. English text ke upar background rang ka patch lagakar wahi jagah Hindi/Hinglish likh diya jata hai.
6. Badli hui image screen ke beech me badi window me khulti hai — pinch zoom, **Save**, **Share**, aur **हिंदी / Hinglish** toggle ke saath.

Photo, game, video — kuch bhi ho, sab chalega, kyunki app text ko photo ki
tarah padhta hai.

## Setup (pehli baar)

1. **Overlay permission** do (floating button ke liye).
2. **Hindi model download** karo (sirf pehli baar internet chahiye, uske baad offline).
3. **Floating button chalu karo** — screenshot ki permission maangega, "Start now" dabao.

## Tech

- Kotlin, Android Views (no Compose — halka aur simple)
- MediaProjection API — screenshot
- ML Kit Text Recognition — offline OCR
- ML Kit Translate (English → Hindi) — offline translation
- Built-in Devanagari → Roman transliterator — Hinglish mode ke liye
- Min SDK 26, Target SDK 34

## Build

GitHub Actions har push par APK banata hai aur **nightly** prerelease me
`ScreenHindi.apk` naam se daal deta hai. Local build ke liye JDK 17 aur
Gradle 8.7 chahiye:

```
gradle assembleDebug
```

## Note

- Screenshot permission har baar app start karne par maangi jati hai — ye
  Android ka rule hai, app ki galti nahi.
- Translation offline hota hai, isliye kabhi-kabhi matlab thoda ajeeb ho
  sakta hai. Samajhne ke liye kaafi hai.
