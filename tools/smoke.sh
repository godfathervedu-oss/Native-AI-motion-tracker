mkdir -p out
run() { # $1 apk, $2 name
  adb uninstall app.poseforge >/dev/null 2>&1
  adb install "$1" > out/$2.install 2>&1; adb logcat -c; adb logcat -b crash -c
  adb shell am start -W -n app.poseforge/.MainActivity >> out/$2.install 2>&1; sleep 30
  adb logcat -b crash -d | head -60 > out/$2.crash
  adb logcat -d | grep -E "AndroidRuntime|PoseForge|chromium.*(ERROR|CONSOLE)" | head -80 > out/$2.txt
  adb exec-out screencap -p > out/$2.png
  if adb shell pidof app.poseforge; then echo ALIVE; else echo DEAD; fi > out/$2.pid
}
run old.apk old
run app/build/outputs/apk/debug/app-debug.apk new
cp out/new.pid out/pid.txt
