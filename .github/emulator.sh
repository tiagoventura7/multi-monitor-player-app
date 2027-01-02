#!/bin/bash
# Players falsos na máquina anfitriã, percurso de teste no emulador e capturas.
set -x
mkdir -p shots
cat > /tmp/ctl.py <<'P'
import socket, subprocess, sys
def up(): return subprocess.Popen([sys.executable, ".github/player_falso.py", "8080", "abc"])
subprocess.Popen([sys.executable, ".github/player_falso.py", "8082", "abc", "antigo"])
p = up(); s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind(("0.0.0.0", 8099)); s.listen()
while True:
    c, _ = s.accept(); m = c.recv(20).decode(); c.close(); p.kill(); p.wait()
    if m == "volta": p = up()
P
python3 /tmp/ctl.py >> shots/falso.txt 2>&1 &
P=com.tiagoventura.mmpapp
adb shell settings put global hide_error_dialogs 1
sleep 15
ss -ltnp | grep -E '80(80|82|99)' >> shots/falso.txt
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell cmd locale set-app-locales $P --locales pt-PT
adb logcat -c
# Várias voltas seguidas, para apanhar falhas intermitentes (VOLTAS=1 numa execução normal).
for v in $(seq ${VOLTAS:-1}); do adb shell pm clear $P >/dev/null; adb shell cmd locale set-app-locales $P --locales pt-PT; adb shell am instrument -w $P.test/androidx.test.runner.AndroidJUnitRunner; done | tee shots/testes.txt
adb logcat -d -s TOUR RESULT AndroidRuntime MMP > shots/log.txt
adb logcat -d -b main,system,crash | tail -40000 > shots/logcat.txt
adb pull /sdcard/shots shots/ecras
# A versão final (reduzida pelo R8) também tem de abrir e encontrar.
adb uninstall $P.test; adb uninstall $P; adb install app/build/outputs/apk/release/app-release.apk; adb logcat -c
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1; sleep 15
adb logcat -d -s AndroidRuntime MMP | tee shots/final.txt; adb exec-out screencap -p > shots/final.png
cat shots/log.txt; [ "$(grep -c "^OK" shots/testes.txt)" = "${VOLTAS:-1}" ] && grep -q "encontrado 10.0.2.2:8080" shots/final.txt
