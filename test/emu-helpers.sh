ADB=~/Android/Sdk/platform-tools/adb
dump() { $ADB shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; $ADB shell cat /sdcard/u.xml; }
screen() { dump | grep -o 'text="[A-Z-]*\(SCREEN\|FEED\|VIDEO\)"\|text="Stories"' | head -2 | tr '\n' ' '; echo; }
tapd() { b=$(dump | grep -o "$1[^>]*bounds=\"[^\"]*\"" | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]*' | tr '\n' ' '); [ -z "$b" ] && { echo "NOT FOUND: $1"; return 1; }; set -- $b; $ADB shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 )); }
log() { $ADB logcat -d -s FakeSnap:I | grep -o "SCREEN.*\|START.*" | tr '\n' '|'; echo; }
clr() { $ADB logcat -c; }
tab() { case $1 in chat) x=135;; camera) x=405;; stories) x=675;; spotlight) x=945;; esac; $ADB shell input tap $x 2247; }
