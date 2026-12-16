"""Run on an unlocked, connected test device (ANDROID_SERIAL selects it)."""
import argparse
import re
import subprocess
import time

parser = argparse.ArgumentParser()
parser.add_argument("task", choices=["seed", "cold", "suite"])
parser.add_argument("--count", type=int, default=1)
args = parser.parse_args()
package = "com.yuejing.reader.perftest"

def adb(*cmd):
    return subprocess.check_output(["adb", *cmd], text=True, timeout=30)

def run(task):
    startup = adb("shell", "am", "start", "-S", "-W", "-n",
                  package + "/com.yuejing.reader.MainActivity", "--es", "bench", task)
    total = re.search(r"TotalTime: (\d+)", startup)
    print("launch", task, total.group(1) if total else -1, flush=True)
    pid = adb("shell", "pidof", "-s", package).strip()
    until = time.monotonic() + (240 if task == "suite" else 25)
    previous = []
    while time.monotonic() < until:
        time.sleep(3 if task == "suite" else 1)
        if not pid.isdigit():
            raise SystemExit("Test app process unavailable")
        path = f"/sdcard/Android/data/{package}/files/bench-{pid}.txt"
        data = adb("shell", f"if test -f {path}; then cat {path}; fi")
        lines = data.splitlines(keepends=True)
        complete = [line.strip() for line in lines if line.endswith("\n")]
        if complete[:len(previous)] != previous:
            raise SystemExit("Test log changed during run")
        for line in complete[len(previous):]:
            print(line, flush=True)
            if line == "done " + task:
                return
            if line.startswith("failed "):
                raise SystemExit(1)
        previous = complete
    raise SystemExit("No completion marker for " + task)

for _ in range(args.count):
    run(args.task)
