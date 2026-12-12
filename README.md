# EVA — personal Android phone assistant

"Hey EVA" bolo -> transparent voice screen (particle orb + waveform) kisi bhi screen ke upar aati hai,
EVA tumhari baat sunti hai aur phone khud chalati hai (app kholna, tap, scroll, type, WhatsApp message, alarm, volume, ...).

Brain: **Claude** ya **Gemini** (setup page me switch). Koi backend nahi, sab phone par.

## APK banane ke 2 tareeke

### A) GitHub (PC ki zarurat nahi, free)
1. github.com par naya **private** repo banao.
2. Is poore folder ki saari files upload karo (`.github` folder samet).
3. Repo > **Actions** > "Build EVA APK" > Run workflow.
4. 4-5 min baad run khulega > neeche **Artifacts > EVA-APK** download > zip me `app-debug.apk`.
5. Phone me install karo (Unknown sources allow).

### B) Android Studio
Folder open karo > Build > Build APK(s).

## Pehli baar setup (phone par)
1. EVA app kholo: Mic permission > Allow.
2. Accessibility > EVA ON (agar grey ho: App info > 3 dots > Allow restricted settings).
3. Battery > Unrestricted (Realme: Auto-launch + Allow background activity ON).
4. API key daalo (Claude: console.anthropic.com, Gemini: aistudio.google.com).
5. "EVA shuru karo". Ab "Hey EVA, YouTube kholo aur lofi search karo" bolo.

## Safety
- Send / post / delete / pay / call / install jaise buttons se pehle popup me permission puchhti hai.
- Password, PIN, OTP fields EVA nahi bharti. Lock screen bypass nahi hota (locked phone par EVA bolegi "unlock karo").
- Stop: voice screen ka "Cancel voice", ya kaam ke dauran dikhne wala STOP.

## Limits
- Locked phone par sirf baat, alarm, timer, volume, torch, notification padhna chalta hai.
- Kuch screens (games, DRM video, banking apps) screen-reading block karte hain.
- Google speech recognizer ke "beep" aur kuch phones ki battery policy wake word ko kabhi-kabhi rok sakti hai.

## v2 (naya)
- Poori personality: dost jaisa funny Hinglish, roast, games, stories, memory, serious mood me jokes band.
- Claude me internet search (built-in). Gemini me browser_search tool.
- Bolte waqt "STOP" / "ruko" bolke EVA ko rok sakte ho.
- Phone restart ke baad "Hey EVA" khud shuru.
- Icon ab "E".
