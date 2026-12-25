import pathlib

p = pathlib.Path("android/app/src/main/AndroidManifest.xml")
s = p.read_text(encoding="utf-8")

if "android.intent.action.TTS_SERVICE" not in s:
    block = (
        "    <queries>\n"
        "        <intent>\n"
        '            <action android:name="android.intent.action.TTS_SERVICE" />\n'
        "        </intent>\n"
        "    </queries>\n\n"
    )
    s = s.replace("    <application", block + "    <application", 1)
    p.write_text(s, encoding="utf-8")
    print("Manifest diperbarui")
else:
    print("Manifest sudah berisi queries TTS")
