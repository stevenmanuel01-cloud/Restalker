#!/bin/bash
# 1.1.15: the look at the REAL stores from the virtual phone (ProbeTests, asked for by name). Nothing is signed in to or ordered; round 2 puts one item into a guest cart and takes it out again.
P=com.restalker.mobile
adb install -r -g apk/outputs/apk/debug/app-debug.apk
adb install -r -g apk/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c 2>/dev/null || true
EXTRA=""; [ -n "${RK_ONLY:-}" ] && EXTRA="-e only $RK_ONLY"
adb shell am instrument -w -r -e debug false -e probe 1 $EXTRA -e class $P.ProbeTests $P.test/androidx.test.runner.AndroidJUnitRunner > probe_out.txt 2>&1
echo "=== PROBE NOTES (from the phone's log)"
adb logcat -d -v raw -s RKPROBE:I | cut -c1-3300
echo "=== the run itself"
grep -E "^OK|FAILURES|Tests run|Process crashed|INSTRUMENTATION_RESULT|shortMsg|longMsg" probe_out.txt | cut -c1-300 | tail -12
echo "=== crash notes (if any)"
adb logcat -d -b crash -t 80 2>/dev/null | cut -c1-260 | tail -40
exit 0
