git checkout 6169f39 -- app/src/main/java/com/livetranslation/app/GeminiLiveClient.kt
python3 -c '
p = "app/src/main/java/com/livetranslation/app/GeminiLiveClient.kt"
s = open(p).read()
s = s.replace("USAGE_MEDIA", "USAGE_ASSISTANCE_NAVIGATION_GUIDANCE", 1)
s = s.replace("USAGE_ALARM", "USAGE_ASSISTANCE_NAVIGATION_GUIDANCE")
s = s.replace("preferredDevice = speaker", "// speaker default")
s = s.replace("onCaptionUpdate(captionBuffer.toString().trim())", """val disp = if (targetLanguage.equals("Hindi", true)) captionBuffer.toString().replace("क","k").replace("ख","kh").replace("ग","g").replace("घ","gh").replace("च","ch").replace("छ","chh").replace("ज","j").replace("झ","jh").replace("ट","t").replace("ठ","th").replace("ड","d").replace("ढ","dh").replace("ण","n").replace("त","t").replace("थ","th").replace("द","d").replace("ध","dh").replace("न","n").replace("प","p").replace("फ","ph").replace("ब","b").replace("भ","bh").replace("म","m").replace("य","y").replace("र","r").replace("ल","l").replace("व","v").replace("श","sh").replace("ष","sh").replace("स","s").replace("ह","h").replace("ा","aa").replace("ि","i").replace("ी","ee").replace("ु","u").replace("ू","oo").replace("े","e").replace("ै","ai").replace("ो","o").replace("ौ","au").replace("ं","n").replace("्","") else captionBuffer.toString(); onCaptionUpdate(disp.trim())""")
open(p, "w").write(s)
'
git add . && git commit -m "Clean build with navigation audio and Roman Hindi" && git push
