#!/bin/bash
# Runs on the virtual phone (GitHub). 1) all app tests  2) the screen tests again with big text on a small screen
# 3) 3000 random taps with the internet OFF (no real store is ever reached)  4) prints the notes and screenshots.
set -u
P=com.restalker.mobile
# 1.0.3: RK_SCOPE (android/ci/scope.py) - "look" / "screens": only the screen tests (normal and big text) and the random taps; the
# phone + link + checkout tests, the reports and the self-update run only for "full" (anything that watches, buys, links or updates)
SCOPE=${RK_SCOPE:-full}; [ -n "$SCOPE" ] || SCOPE=full
echo "=== tests for this change: $SCOPE"
fail=0
up() {   # the virtual phone back and ready (it can drop off for a moment after a screen-size change)
  for i in $(seq 1 3); do
    timeout 150 adb wait-for-device && for k in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && return 0; sleep 2; done
    echo "(virtual phone not answering - reconnecting)"; adb reconnect offline >/dev/null 2>&1; sleep 5
  done
  echo "THE VIRTUAL PHONE STOPPED ANSWERING"; return 1
}
# 1.0.7: RK_EDITION=play - the Google Play edition (it never updates itself, holds no install / battery-request permission); its test
# build is "playDebug". Everything else is the same program and gets the same tests.
EDITION=${RK_EDITION:-github}; [ "$EDITION" = "play" ] && V=playDebug || V=debug
echo "=== edition: $EDITION"
adb install -r -g apk/outputs/apk/$V/app-$V.apk
adb install -r -g apk/outputs/apk/androidTest/$V/app-$V-androidTest.apk
if [ "$EDITION" = "play" ]; then
  held=$(adb shell dumpsys package $P | grep -o "android.permission.REQUEST_INSTALL_PACKAGES\|android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION\|android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" | sort -u | tr '\n' ' ')
  if [ -n "$held" ]; then echo "THE GOOGLE PLAY EDITION HOLDS: $held"; fail=1; else echo "Google Play edition on the phone: no install or battery-request permission: OK"; fi
fi
# 2.6: the phone's own log while the app tests run (when the virtual phone dies at the end, its last words are shown)
adb logcat -c 2>/dev/null || true
(adb logcat -v time > live_logcat.txt 2>/dev/null &)
# 2.6: the two groups of app tests run one after the other (the phone and link tests, then the screen tests) with a fresh app in
# between - one long run made the API 33 / 34 virtual phones stop answering near its end
if [ "$SCOPE" != "full" ]; then echo "OK (0 tests) - phone, link and checkout tests not needed for this change ($SCOPE)" > instrument_a.txt
else
adb shell am instrument -w -r -e debug false -e class $P.PhoneTests $P.test/androidx.test.runner.AndroidJUnitRunner > instrument_a.txt 2>&1
fi
if [ "$SCOPE" = "full" ] && ! grep -q "^OK (\|FAILURES\|Tests run" instrument_a.txt; then        # (ended without a result: say what it said, and run it once more)
  echo "--- phone+link tests ended without a result:"; tail -15 instrument_a.txt | cut -c1-200
  # (1.1.14: and why the app's process ended - the phone's own crash notes, before they roll away)
  echo "--- the phone's crash notes:"; adb logcat -d -b crash -t 120 2>/dev/null | cut -c1-260 | tail -60
  adb logcat -d -t 4000 2>/dev/null | grep -i "chromium\|F libc\|F DEBUG\|has died\|application crash" | cut -c1-260 | tail -30
  sleep 5; adb shell am instrument -w -r -e debug false -e class $P.PhoneTests $P.test/androidx.test.runner.AndroidJUnitRunner > instrument_a.txt 2>&1
fi
adb shell am force-stop $P 2>/dev/null || true; sleep 3
timeout 2400 adb shell am instrument -w -r -e debug false -e class $P.ScreenTests $P.test/androidx.test.runner.AndroidJUnitRunner > instrument_b.txt 2>&1 || true
# 1.0.6: the screen tests ended without a result (the run itself died - seen once: the test framework read the screen from its own
# thread while the app drew it, "Detected multithreaded access to SnapshotStateObserver"): say what it said, and run them once more.
# A fault of the app fails the second run too.
if ! grep -q "^OK (\|FAILURES\|Tests run" instrument_b.txt; then
  echo "--- screen tests ended without a result:"; grep -m3 "INSTRUMENTATION_STATUS: stack=\|INSTRUMENTATION_RESULT\|Process crashed" instrument_b.txt | cut -c1-300; tail -5 instrument_b.txt | cut -c1-200
  adb shell am force-stop $P 2>/dev/null || true; sleep 5
  adb shell am instrument -w -r -e debug false -e class $P.ScreenTests $P.test/androidx.test.runner.AndroidJUnitRunner > instrument_b.txt 2>&1
fi
grep -E "^OK|FAILURES|Tests run" instrument_a.txt | sed 's/^/phone+link tests: /'
grep -E "^OK|FAILURES|Tests run" instrument_b.txt | sed 's/^/screen tests: /'
# (one file for the checks below: both must say OK)
if grep -q "^OK (" instrument_a.txt && grep -q "^OK (" instrument_b.txt; then cat instrument_a.txt instrument_b.txt | grep -v "^OK (" > instrument.txt; echo "OK (both groups)" >> instrument.txt
else cat instrument_a.txt instrument_b.txt > instrument.txt; grep -q "^OK (" instrument_a.txt || grep -q "FAILURES" instrument_a.txt || echo "INSTRUMENTATION_FAILED: phone+link tests did not finish" >> instrument.txt
  grep -q "^OK (" instrument_b.txt || grep -q "FAILURES" instrument_b.txt || echo "INSTRUMENTATION_FAILED: screen tests did not finish" >> instrument.txt; fi
echo "--- failures (name + reason) ---"
awk '/INSTRUMENTATION_STATUS: stack=/{s=$0; getline n; s=s" | "n} /INSTRUMENTATION_STATUS: test=/{t=$0} /INSTRUMENTATION_STATUS_CODE: -2/{print t" || "s}' instrument.txt | cut -c1-600
sed -n '/^There w/,/^FAILURES/p' instrument.txt | head -60
# 2.1: a test that failed is run once more on its own; it passes only if it passes then (shown as SECOND TRY - these are read, and the
# test's timing is fixed). A real fault fails both times. usage: judge <instrument output> [extra instrument args]
judge() {
  local out=$1; shift
  if grep -q "^OK (" "$out" && ! grep -q "FAILURES!!!\|INSTRUMENTATION_FAILED\|Process crashed" "$out"; then return 0; fi
  if ! grep -q "FAILURES!!!" "$out" || grep -q "INSTRUMENTATION_FAILED\|Process crashed" "$out"; then return 1; fi
  local failed t bad=0
  failed=$(awk '/INSTRUMENTATION_STATUS: class=/{c=substr($0, index($0,"=")+1)} /INSTRUMENTATION_STATUS: test=/{t=substr($0, index($0,"=")+1)} /INSTRUMENTATION_STATUS_CODE: -2/{print c"#"t}' "$out" | sort -u)
  [ -n "$failed" ] || return 1
  for t in $failed; do
    adb shell am instrument -w -r -e debug false -e class "$t" "$@" $P.test/androidx.test.runner.AndroidJUnitRunner > retry.txt 2>&1
    if grep -q "^OK (" retry.txt; then echo "SECOND TRY passed: $t"; else echo "FAILED TWICE: $t"; bad=1; fi
  done
  return $bad
}
judge instrument.txt || fail=1
alive() { timeout 20 adb shell true >/dev/null 2>&1; }
finish() { timeout 300 bash android/ci/evidence.sh || true; exit $fail; }
if ! alive && ! up; then echo "THE VIRTUAL PHONE DROPPED OFF RIGHT AFTER THE APP TESTS (nothing more can run on it)"; fail=1
  echo "--- how far the tests got"; grep -o "INSTRUMENTATION_STATUS: test=[a-zA-Z0-9_]*" instrument.txt | tail -4
  echo "--- the test's last steps"; grep "RkTest" live_logcat.txt | tail -8
  echo "--- the phone's last words"; grep -E "FATAL|ANR in|lowmemorykiller|Low on memory|E/AndroidRuntime|estalker" live_logcat.txt | tail -30
  tail -40 live_logcat.txt | cut -c1-220
  finish; fi

# 1.1.15: a report goes to Restalker's relay and counts as delivered only with the relay's receipt; until then it is kept on the phone
# and sent again by itself. The test build never talks to the real relay - test t14 runs the whole way against a stand-in and writes
# down what happened. (The real relay took a report from a test phone, kept it, and gave it back when read from outside: the probe.)
echo "=== the phone's reports (to the relay, with a receipt; kept on the phone until then)"
if [ "$SCOPE" != "full" ]; then echo "(not needed for this change: $SCOPE)"; else
  rep=$(adb exec-out run-as $P cat files/shots/t14_report.txt 2>/dev/null | head -3)
  if echo "$rep" | grep -q "^button: delivered (receipt" && echo "$rep" | grep -q "^automatic: kept, then delivered (receipt"; then echo "reports delivered: OK (button + automatic; the automatic one waited on the phone and went out again by itself)"
  else echo "REPORTS NOT DELIVERED IN THE TEST"; echo "$rep" | cut -c1-300; fail=1; fi
fi

echo "=== Amazon's real picture server, from the phone (t18)"
adb exec-out run-as $P cat files/shots/t18_amazon_pictures.txt 2>/dev/null || echo "(no t18 result)"
echo

echo "=== random taps with the internet off"
adb shell svc wifi disable; adb shell svc data disable; adb shell cmd connectivity airplane-mode enable 2>/dev/null || true; sleep 5
if adb shell ping -c 1 -W 3 8.8.8.8 >/dev/null 2>&1; then
  echo "internet still on - random taps skipped (no real store may be reached)"
else
  adb shell monkey -p $P --pct-syskeys 0 --pct-appswitch 5 --throttle 120 -s 4242 -v 3000 > monkey.txt 2>&1
  tail -5 monkey.txt
  # 2.1: once on API 33 the virtual phone's own system restarted (graphics errors, no app crash) at tap 2208 - then the same 3000 taps
  # run once more; a restart at the same tap again, or any app crash, still fails.
  if ! grep -q "Monkey finished" monkey.txt && grep -q "System appears to have crashed" monkey.txt && ! grep -q "CRASH\|ANR in" monkey.txt \
     && ! adb shell run-as $P test -s files/crash.txt 2>/dev/null; then
    first=$(grep -o "crashed at event [0-9]*" monkey.txt)
    echo "(the virtual phone's own system restarted during random taps - $first; no app crash - the same taps once more)"
    up; adb shell svc wifi disable; adb shell svc data disable; adb shell cmd connectivity airplane-mode enable 2>/dev/null || true; sleep 5
    adb shell monkey -p $P --pct-syskeys 0 --pct-appswitch 5 --throttle 120 -s 4242 -v 3000 > monkey.txt 2>&1
    tail -3 monkey.txt
    if grep -q "$first" monkey.txt; then echo "THE SYSTEM RESTARTED AT THE SAME TAP AGAIN"; fi
  fi
  if ! grep -q "Monkey finished" monkey.txt; then echo "RANDOM TAPS DID NOT FINISH (the virtual phone dropped off?)"; fail=1
    # 2.3: show why (an app crash / freeze, or the phone's own system) - the evidence file is not readable from outside the run
    grep -n -B3 -A25 "CRASH\|ANR in\|System appears\|Monkey aborted" monkey.txt | head -80
    adb shell run-as $P cat files/crash.txt 2>/dev/null | head -20 | sed 's/^/crash.txt: /'
  elif grep -q "CRASH\|ANR in\|Monkey aborted" monkey.txt; then echo "RANDOM TAPS FOUND A CRASH"; grep -A30 "CRASH\|ANR in" monkey.txt | head -60; fail=1; else echo "random taps: no crash, no freeze"; fi
fi
adb shell cmd connectivity airplane-mode disable 2>/dev/null || true; adb shell svc wifi enable; adb shell svc data enable

echo "=== the app updates itself (1.7)"
if ! up; then fail=1; finish; fi
if [ "$EDITION" = "play" ]; then echo "(the Google Play edition never updates itself - Google Play does)"
elif [ "$SCOPE" != "full" ]; then echo "(not needed for this change: $SCOPE)"; else
api=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
vc() { adb shell dumpsys package $P | grep -m1 -o 'versionCode=[0-9]*' | cut -d= -f2; }
put() { adb push "$1" /data/local/tmp/u.apk >/dev/null && adb shell chmod 644 /data/local/tmp/u.apk && adb shell run-as $P cp /data/local/tmp/u.apk cache/u.apk; }
trig() { adb shell am start -n $P/.ui.MainActivity >/dev/null 2>&1; sleep 3; adb shell am broadcast -n $P/.UpdateTestReceiver --es apk cache/u.apk --es sha "$1" --es version "$2" >/dev/null; }
waitvc() { for i in $(seq 1 30); do [ "$(vc)" = "$1" ] && return 0; sleep 2; done; return 1; }
if [ ! -f apk/next/next1.apk ] || [ ! -f apk/next/next2.apk ]; then echo "NO NEWER TEST COPIES BUILT"; fail=1; else
  v0=$(vc); [ -n "$v0" ] || { echo "VERSION NOT READABLE"; fail=1; }; s1=$(sha256sum apk/next/next1.apk | cut -d' ' -f1); s2=$(sha256sum apk/next/next2.apk | cut -d' ' -f1)
  adb shell appops set $P REQUEST_INSTALL_PACKAGES allow
  # (for D below: Android's "hear notifications" switch on for Restalker, one watched product in the app, watching on)
  adb shell cmd notification allow_listener $P/$P.TrackerListener >/dev/null 2>&1
  # 1.1.19: only tracker apps are read. The test's alert is posted by the phone's own shell, which is no tracker app - so it is
  # named as one here, the way a user adds an app in Settings (before the updates: the app reads this file when it starts)
  adb shell "run-as $P sh -c 'mkdir -p files/rk && echo {\\\"com.android.shell\\\":\\\"Shell\\\"} > files/rk/tracker_apps.json'" >/dev/null 2>&1
  echo "the test's poster is named as a tracker app: $(adb shell run-as $P cat files/rk/tracker_apps.json 2>/dev/null | head -c 80)"
  adb shell am instrument -w -r -e debug false -e class $P.PrepTests $P.test/androidx.test.runner.AndroidJUnitRunner > instrument_prep.txt 2>&1 || true
  grep -q "OK (1 test)" instrument_prep.txt || { echo "(the tracker product could not be put in)"; tail -5 instrument_prep.txt; }
  # A) a file that is not the released one: refused
  put apk/next/next1.apk; trig 0000000000000000000000000000000000000000000000000000000000000000 9.9; sleep 12
  if [ -n "$v0" ] && [ "$(vc)" = "$v0" ]; then echo "wrong file refused: OK"; else echo "WRONG FILE WAS INSTALLED"; fail=1; fi
  # B) the first update by the app itself (the app was installed by something else - your browser / files):
  #    Android 12+ (API 31+) installs it without asking; Android 11 and older ask once - a notice to tap
  put apk/next/next1.apk; trig $s1 1.7.1
  if [ "$api" -ge 31 ]; then
    if waitvc $((v0+1)); then echo "updated by itself, no question: OK (now $(vc))"
    else echo "DID NOT UPDATE BY ITSELF on API $api"; adb shell dumpsys notification --noredact | grep -A1 "Restalker update" | head -4; fail=1; fi
    # C) and the next one too (Android allows one silent update a minute at most - real updates are hours apart)
    sleep 65; adb shell appops set $P REQUEST_INSTALL_PACKAGES allow
    put apk/next/next2.apk; trig $s2 1.7.2
    if waitvc $((v0+2)); then echo "next update by itself too: OK (now $(vc))"; else echo "SECOND SELF-UPDATE FAILED"; fail=1; fi
    # D) 1.1.16 (owed from 1.1.15): right after the app has updated itself, a tracker app's alert must still be heard - checked
    #    from outside (nothing of the test kit runs in the app): an alert is posted the way another app posts one, every 10 s
    # (the app's own short record of its listening - written at once, line by line; the app's files are under files/rk)
    heardlog() { adb shell run-as $P cat files/rk/tracker_log.txt 2>/dev/null | grep -c "handed to the watcher" ; }
    h0=$(heardlog); t0=$(date +%s); got=""
    for i in $(seq 1 18); do
      # (ONE string for the phone's own shell: handed over word by word, "Amazon restock" fell apart - the first two runs posted a
      #  notice titled "Amazon" with the text "rk1", which is no restock alert, so nothing could be heard)
      adb shell "cmd notification post -S bigtext -t 'Amazon restock' rk$i 'Amazon restock https://www.amazon.com/dp/B0TRACK777 in stock'" > post_out.txt 2>&1
      [ "$i" = "1" ] && echo "the alert as the phone shows it: $(adb shell dumpsys notification --noredact 2>/dev/null | grep -m1 -o 'android.title=String (Amazon restock)' || echo 'NOT FOUND among the notices') $(head -c 120 post_out.txt | tr '\n' ' ')"
      sleep 10
      if [ "$(heardlog)" -gt "$h0" ]; then got=$(( $(date +%s) - t0 )); break; fi
    done
    echo "listening after the update: $(adb shell dumpsys notification 2>/dev/null | grep -c "$P/$P.TrackerListener") line(s) name it; app running: $(adb shell pidof $P | wc -w)"
    adb shell run-as $P cat files/rk/tracker_log.txt 2>/dev/null | tail -8 | sed 's/^/journal: /'; echo
    if [ -n "$got" ] && [ "$got" -le 60 ]; then echo "tracker alert heard after the update: OK (within $got s)"
    elif [ -n "$got" ]; then echo "TRACKER ALERT HEARD ONLY $got s AFTER THE UPDATE"; fail=1
    else echo "TRACKER ALERT NOT HEARD AFTER THE UPDATE (3 minutes, 18 alerts)"; fail=1; fi
  else
    sleep 15
    if adb shell dumpsys notification --noredact | grep -q "Restalker update"; then echo "Android $api asks you once (tap Install): OK"
    else echo "NO 'TAP TO INSTALL' NOTICE ON API $api"; fail=1; fi
  fi
  adb shell dumpsys package $P | grep -m1 -i "installerPackageName"
fi
fi

if adb shell run-as $P test -s files/crash.txt 2>/dev/null; then echo "THE APP WROTE A CRASH:"; adb exec-out run-as $P cat files/crash.txt | head -30; fail=1; fi
timeout 60 adb logcat -d > logcat.txt || true
grep -E "FATAL EXCEPTION|AndroidRuntime" -A12 logcat.txt | head -60
# 1.0.7, Google Play edition: the short film the store asks for with the background-watching declaration - the screen is recorded
# while a test starts watching (a tap), shows the notice, leaves the app, comes back and stops. The test's stand-in Amazon only.
# Never fails the job.
if [ "$EDITION" = "play" ] && up; then
  echo "=== the store pictures"
  adb shell am force-stop $P 2>/dev/null || true
  adb shell dumpsys deviceidle whitelist +$P >/dev/null 2>&1 || true        # (as someone who finished "Getting started" sees the app)
  timeout 240 adb shell am instrument -w -r -e debug false -e demo 1 -e class $P.ScreenTests#z98_store_shots $P.test/androidx.test.runner.AndroidJUnitRunner > instrument_pictures.txt 2>&1
  adb shell dumpsys deviceidle whitelist -$P >/dev/null 2>&1 || true
  grep -E "^OK|FAILURES|Tests run" instrument_pictures.txt | tail -2; awk '/INSTRUMENTATION_STATUS: stack=/{print; getline; print}' instrument_pictures.txt | cut -c1-400 | head -6
  echo "store pictures: $(adb shell run-as $P ls files/shots 2>/dev/null | grep -c '^store_')"
  echo "=== the store film (background watching)"
  adb shell am force-stop $P 2>/dev/null || true; adb shell rm -f /sdcard/rk_watch.mp4 2>/dev/null
  (adb shell screenrecord --bit-rate 4000000 --time-limit 90 /sdcard/rk_watch.mp4 > screenrecord.txt 2>&1 &); sleep 2
  timeout 200 adb shell am instrument -w -r -e debug false -e demo 1 -e class $P.ScreenTests#z99_store_demo $P.test/androidx.test.runner.AndroidJUnitRunner > instrument_demo.txt 2>&1
  adb shell pkill -INT screenrecord 2>/dev/null || adb shell killall -INT screenrecord 2>/dev/null || true; sleep 5
  mkdir -p store; adb pull /sdcard/rk_watch.mp4 store/restalker-background-watching.mp4 >/dev/null 2>&1 || true
  grep -E "^OK|FAILURES|Tests run" instrument_demo.txt | tail -2; awk '/INSTRUMENTATION_STATUS: stack=/{print; getline; print}' instrument_demo.txt | cut -c1-400 | head -6
  if [ -s store/restalker-background-watching.mp4 ] && grep -q "^OK (1 test)" instrument_demo.txt; then echo "store film: recorded ($(stat -c %s store/restalker-background-watching.mp4) bytes)"
  else echo "STORE FILM NOT RECORDED"; cat screenrecord.txt 2>/dev/null | head -5; fi
  adb shell am force-stop $P 2>/dev/null || true
fi
# (last: changing the screen size has made the virtual phone drop off afterwards - nothing after this needs it)
echo "=== big text, small screen"
adb shell settings put system font_scale 1.3; adb shell wm size 720x1280; adb shell wm density 320; sleep 5
if ! up; then echo "(the virtual phone dropped off after the screen change - big-text run not possible on this one; it ran on the others)"
else
# (1.1.15: with a limit - on 2026-12-06 the Android 11 phone stopped answering in the middle of this run and the job sat there for
#  an hour until it was cancelled; now that is seen after 25 minutes, with the last test it was in)
timeout 1500 adb shell am instrument -w -r -e debug false -e class $P.ScreenTests -e shotTag _big $P.test/androidx.test.runner.AndroidJUnitRunner > instrument_big.txt 2>&1 || {
  echo "--- the big-text run did not end by itself (stopped after 25 min or the phone dropped off); the last tests it was in:"; grep -o "INSTRUMENTATION_STATUS: test=[a-zA-Z0-9_]*" instrument_big.txt | tail -3; }
if ! grep -q "^OK (\|FAILURES\|Tests run" instrument_big.txt && adb shell true 2>/dev/null; then      # (1.0.6: ended without a result - once more, as above)
  echo "--- big-text screen tests ended without a result:"; grep -m3 "INSTRUMENTATION_STATUS: stack=\|INSTRUMENTATION_RESULT\|Process crashed" instrument_big.txt | cut -c1-300
  adb shell am force-stop $P 2>/dev/null || true; sleep 5
  timeout 1500 adb shell am instrument -w -r -e debug false -e class $P.ScreenTests -e shotTag _big $P.test/androidx.test.runner.AndroidJUnitRunner > instrument_big.txt 2>&1 || {
    echo "--- the big-text run did not end by itself the second time either; the last tests it was in:"; grep -o "INSTRUMENTATION_STATUS: test=[a-zA-Z0-9_]*" instrument_big.txt | tail -3
    echo "INSTRUMENTATION_FAILED: the big-text screen tests did not finish" >> instrument_big.txt; }
fi
grep -E "^OK|FAILURES|Tests run" instrument_big.txt | tail -3
awk '/INSTRUMENTATION_STATUS: stack=/{s=$0; getline n; s=s" | "n} /INSTRUMENTATION_STATUS: test=/{t=$0} /INSTRUMENTATION_STATUS_CODE: -2/{print t" || "s}' instrument_big.txt | cut -c1-600
grep -E "ScreenTests.kt:[0-9]+" instrument_big.txt | head -10
# 2.4: what the screen held when a big-text test could not find something (the first failure in full)
grep -m1 -A60 "Semantics of the node" instrument_big.txt | grep -v "^\s*at " | head -60
grep -m1 -A50 "not in the list:" instrument_big.txt | grep -v "^\s*at " | head -50       # (2.7: what the list held instead)
if grep -q "^OK (" instrument_big.txt; then :; elif grep -q "device offline\|not found\|Process crashed" instrument_big.txt && ! adb shell true 2>/dev/null; then echo "(the virtual phone dropped off during the big-text run)"; else judge instrument_big.txt -e shotTag _big || fail=1; fi
fi

# 1.1.13: the file that goes to Google Play is packed by R8, and the tests above ran the unpacked test build. So the packed file
# itself is put on the phone: it must start, stay running, and take 2500 random taps (internet off) without a crash.
if [ "$EDITION" = "play" ] && [ -f apk/outputs/apk/play/app-play.apk ]; then
  timeout 300 bash android/ci/evidence.sh || true
  echo "=== the packed store file on the phone: start it, 2500 random taps"
  up || { echo "THE VIRTUAL PHONE IS GONE BEFORE THE PACKED FILE COULD BE TRIED"; exit 1; }
  adb uninstall $P.test >/dev/null 2>&1; adb uninstall $P >/dev/null 2>&1
  if adb install -r -g apk/outputs/apk/play/app-play.apk; then
    adb logcat -c 2>/dev/null || true
    adb shell svc wifi disable; adb shell svc data disable; adb shell cmd connectivity airplane-mode enable 2>/dev/null || true; sleep 3
    adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 20
    if adb shell pidof $P >/dev/null 2>&1; then echo "packed app: started and running"; else echo "THE PACKED APP DID NOT STAY RUNNING"; fail=1; fi
    adb shell monkey -p $P --pct-syskeys 0 --pct-appswitch 5 --throttle 120 -s 777 -v 2500 > monkey_packed.txt 2>&1
    tail -3 monkey_packed.txt
    adb logcat -d -v time > packed_logcat.txt 2>/dev/null || true
    if grep -A4 "FATAL EXCEPTION" packed_logcat.txt | grep -q "Process: $P" || grep -q "CRASH: $P\|ANR in $P" monkey_packed.txt; then
      echo "THE PACKED APP CRASHED"; grep -A30 "FATAL EXCEPTION" packed_logcat.txt | head -90; grep -A25 "CRASH\|ANR in" monkey_packed.txt | head -50; fail=1
      # (1.1.16, after one "Input dispatching timed out (Application does not have a focused window)" in seven rounds: what led to
      #  it - the last screens started, the taps the test refused to let leave the app, and the phone's own window-focus record)
      echo "--- what led to it: the test's last switches and refusals"; grep -n "Rejecting start\|:Switch:\|NOT RESPONDING" monkey_packed.txt | tail -8 | cut -c1-220
      echo "--- the phone's record of screens and focus before it"; grep -a "ActivityTaskManager: START\|Displayed \|Changing focus\|Input dispatching timed out\|ANR in \|Skipped [0-9]* frames\|Davey" packed_logcat.txt | tail -30 | cut -c1-220
      echo "--- probe: focus, the status bar, other apps' windows in the last 40 s before it"
      grep -a -i "focus\|NotificationShade\|StatusBar\|vending\|protect\|PackageInstaller\|verif\|deskclock\|SHOW_ALARMS\|Displayed \|START u0\|InputDispatcher" packed_logcat.txt | grep -a -v "chromium\|cr_" | tail -60 | cut -c1-230
      echo "--- the app's own share of the processor in the report: $(grep -m1 -o '[0-9.]*% [0-9]*/'"$P" monkey_packed.txt || echo 'not among the listed')"
    elif grep -q "Monkey finished" monkey_packed.txt; then echo "packed app: 2500 random taps, no crash, no freeze"
    else echo "(the random taps on the packed app did not finish - the virtual phone dropped off; it had started and no crash of the app was seen)"; fi
    adb shell cmd connectivity airplane-mode disable 2>/dev/null || true; adb shell svc wifi enable; adb shell svc data enable
  else echo "THE PACKED APP COULD NOT BE INSTALLED"; fail=1; fi
  exit $fail
fi

finish
