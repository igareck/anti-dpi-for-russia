"""Exercise the production Root shell protocol with local firewall fixtures."""
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from zipfile import ZipFile


SESSION = Path(__file__).resolve().parents[1] / "app/src/main/assets/root/session.sh"
OWNER = "10042"
PREFIX = f"IGR{OWNER}"
MARK = "0x49123456"


class RootAppFilterTest(unittest.TestCase):
    def run_session(self, operation, options, datagrams="1", fail_restore=False, android_printf=False):
        with tempfile.TemporaryDirectory(prefix="igareck-app-filter-") as directory:
            root = Path(directory)
            bin_dir = root / "bin"
            bin_dir.mkdir()
            app = root / "app/installed"
            native = app / "lib/x86_64"
            native.mkdir(parents=True)
            (root / "misc").mkdir()
            for interface in ("wlan0", "rmnet0"):
                (root / "net" / interface).mkdir(parents=True)
            apk = app / "base.apk"
            with ZipFile(apk, "w") as archive:
                for name in ("zapret-lib.lua", "zapret-antidpi.lua"):
                    archive.writestr("assets/root/" + name, "-- test fixture\n")

            def executable(path, body):
                path.write_text(body, encoding="utf-8")
                path.chmod(0o700)

            executable(bin_dir / "id", "#!/bin/sh\nprintf '0\\n'\n")
            executable(bin_dir / "chgrp", "#!/bin/sh\nexit 0\n")
            engine = native / "libnfqws2_root.so"
            executable(engine, """#!/bin/sh
for arg in "$@"; do
    case "$arg" in
        --dry-run) exit 0 ;;
        --qnum=*) queue=${arg#--qnum=} ;;
    esac
done
printf '%s 42 0 2 65535 0 0 109 1\n' "$queue" > "$TEST_QUEUE"
exec sleep 30
""")
            firewall = """#!/usr/bin/env python3
import json, os, sys
from pathlib import Path
command = Path(sys.argv[0]).name
args = sys.argv[1:]
event = {"program": command, "args": args}
if command == "iptables-restore":
    event["rules"] = sys.stdin.read()
with open(os.environ["TEST_TRACE"], "a") as log:
    log.write(json.dumps(event) + "\\n")
if command == "iptables-restore":
    if os.environ["TEST_RESTORE_FAIL"] == "1" or not event["rules"].endswith("\\nCOMMIT\\n"):
        sys.exit(1)
if "-xnvL" in args:
    print("4 128 NFQUEUE")
"""
            for name in ("iptables", "iptables-restore"):
                executable(bin_dir / name, firewall)
            path_setup = f"PATH={bin_dir}:$PATH"
            if android_printf:
                # The affected Android 11 printf treats a leading -- as the format.
                path_setup += """
printf() {
    if [ "$1" = -- ]; then
        command printf '%s' '--'
    else
        command printf "$@"
    fi
}
"""
            script = (SESSION.read_text(encoding="utf-8")
                      .replace("PATH=/system/bin:/system/xbin", path_setup)
                      .replace("/data/app/", f"{root}/app/")
                      .replace("/data/misc/", f"{root}/misc/")
                      .replace("/sys/class/net/", f"{root}/net/")
                      .replace("/proc/net/netfilter/nfnetlink_queue", str(root / "queue")))
            trace = root / "trace"
            result = subprocess.run(
                ["sh", "-c", script, "igareck-nfq", operation,
                 str(apk), str(engine), OWNER, *options,
                 "443", "443", "1", "65535", "0", datagrams, "--fixture"],
                input="USE wlan0\nUSE rmnet0\nUSE -\nSTOP\n",
                capture_output=True, text=True, timeout=10,
                env={**os.environ, "TEST_TRACE": str(trace),
                     "TEST_QUEUE": str(root / "queue"), "TEST_RESTORE_FAIL": str(int(fail_restore))},
            )
            events = [json.loads(line) for line in trace.read_text().splitlines()] if trace.exists() else []
            return result, events

    def test_scoped_tcp_udp_and_replies_follow_interface_and_stop(self):
        result, events = self.run_session("scoped", ["10111,10112", MARK])
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("STATE wlan0 4 128", result.stdout)
        self.assertIn("STATE rmnet0 4 128", result.stdout)
        self.assertIn("STATE - 0 0", result.stdout)
        batch, = [event for event in events if event["program"] == "iptables-restore"]
        listeners = [" ".join(event["args"]) for event in events if event["program"] == "iptables"]
        self.assertIn("--noflush", batch["args"])
        self.assertIn(f"--uid-owner 10111 -g {PREFIX}Q", batch["rules"])
        self.assertIn(f"--uid-owner 10112 -g {PREFIX}Q", batch["rules"])
        self.assertNotIn("--uid-owner 10113", batch["rules"])
        self.assertIn(f"--ctdir ORIGINAL -m connmark --mark 0 -j CONNMARK --set-xmark {MARK}", batch["rules"])
        for interface in ("wlan0", "rmnet0"):
            for protocol in ("tcp", "udp"):
                output, = [line for line in listeners if f"-o {interface} -p {protocol}" in line]
                self.assertTrue(output.endswith(f"-j {PREFIX}A"))
            reply, = [line for line in listeners if f"-i {interface} -p tcp" in line]
            self.assertIn(f"--ctdir REPLY -m connmark --mark {MARK}", reply)
            self.assertIn("-j NFQUEUE", reply)
        self.assertTrue(any("-p udp --dport 53 -j RETURN" in line for line in listeners))
        self.assertTrue(all(line.endswith(PREFIX + "Q") for line in listeners if "-xnvL" in line))
        for chain in "AIOQU":
            self.assertTrue(any(line.endswith(f"-F {PREFIX}{chain}") for line in listeners))
            self.assertTrue(any(line.endswith(f"-X {PREFIX}{chain}") for line in listeners))
        self.assertTrue(result.stdout.endswith("CLEAN\n"))

    def test_scoped_restore_formats_each_rule_with_android_printf(self):
        result, events = self.run_session("scoped", ["10111", MARK], android_printf=True)
        batch, = [event for event in events if event["program"] == "iptables-restore"]
        queue = 27100 + int(OWNER) % 256
        self.assertEqual(batch["rules"].splitlines(), [
            "*mangle",
            f"-A {PREFIX}Q -p tcp --syn -m conntrack --ctdir ORIGINAL -m connmark --mark 0 "
            f"-j CONNMARK --set-xmark {MARK}/0xffffffff",
            f"-A {PREFIX}Q -j NFQUEUE --queue-num {queue} --queue-bypass",
            f"-A {PREFIX}A -m owner --uid-owner 10111 -g {PREFIX}Q",
            "COMMIT",
        ])
        self.assertNotIn("ERROR APP_FILTER", result.stdout)
        self.assertIn("STATE wlan0 4 128", result.stdout)
        self.assertTrue(result.stdout.endswith("CLEAN\n"))

    def test_empty_scope_never_installs_global_rules(self):
        for uids in ("", "1000", "10111,", "10111,-1"):
            with self.subTest(uids=uids):
                result, events = self.run_session("scoped", [uids, MARK])
                self.assertEqual(events, [])
                self.assertIn("ERROR APP_FILTER", result.stdout)

    def test_filter_setup_failure_never_attaches_hooks(self):
        result, events = self.run_session("scoped", ["10111", MARK], fail_restore=True)
        self.assertIn("ERROR APP_FILTER", result.stdout)
        self.assertTrue(result.stdout.endswith("CLEAN\n"))
        calls = [" ".join(event["args"]) for event in events]
        self.assertFalse(any("-A OUTPUT" in call or "-A INPUT" in call for call in calls))
        self.assertTrue(any(call.endswith(f"-X {PREFIX}Q") for call in calls))

    def test_system_and_website_scan_keep_original_rules(self):
        for operation, options in (("run", []), ("scan", ["1", "30000", "30063"])):
            with self.subTest(operation=operation):
                result, events = self.run_session(operation, options, datagrams="0")
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertNotIn("iptables-restore", [event["program"] for event in events])
                commands = [" ".join(event["args"]) for event in events]
                outgoing, = [line for line in commands if "-o wlan0 -p tcp" in line]
                incoming, = [line for line in commands if "-i wlan0 -p tcp" in line]
                self.assertIn("-j NFQUEUE", outgoing)
                self.assertIn("-j NFQUEUE", incoming)
                self.assertNotIn("connmark", incoming)
                if operation == "scan":
                    self.assertIn(f"--sport 30000:30063 -m owner --uid-owner {OWNER}", outgoing)
                    self.assertIn("--dport 30000:30063", incoming)
                else:
                    self.assertNotIn("uid-owner", outgoing)


if __name__ == "__main__":
    unittest.main()
