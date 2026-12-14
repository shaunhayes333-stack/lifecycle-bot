import unittest

from release_startup_failure import failure_excerpt


def log(message, pid=4949, tag="AATE.BotService"):
    return f"12-13 20:43:44.607 {pid:5d}  4970 E {tag}: {message}"


class ReleaseStartupFailureTest(unittest.TestCase):
    def test_9504_verifier_register_and_call_stack_survive_long_signature(self):
        signature = ("com.lifecyclebot.engine.FinalDecisionGate$FinalDecision "
                     "com.lifecyclebot.engine.FinalDecisionGate.evaluate(" + "com.lifecyclebot.data.TokenState," * 40 + ")")
        message = ("java.lang.VerifyError: Verifier rejected class com.lifecyclebot.engine.FinalDecisionGate: "
                   + signature + " failed to verify: " + signature
                   + ": [0x6B43] copy1 v60<-v320 type=Undefined cat=3 (classes2.dex)")
        text = "\n".join([
            log(message),
            log("DownloadProgressMonitor: unrelated", pid=3301, tag="MDD"),
            log("\tat com.lifecyclebot.engine.BotService.startBot(Unknown Source:2347)"),
            log("\tat com.lifecyclebot.engine.BotService$deferStartUntilServiceReady6516$1.invokeSuspend(Unknown Source:194)"),
            log("\tat java.lang.Thread.run(Thread.java:1012)"),
        ])
        result = failure_excerpt(text)
        self.assertIn("java.lang.VerifyError", result)
        self.assertIn("FinalDecisionGate", result)
        self.assertIn("[0x6B43] copy1 v60<-v320 type=Undefined cat=3", result)
        self.assertIn("BotService.startBot", result)
        self.assertIn("deferStartUntilServiceReady6516", result)
        self.assertNotIn("DownloadProgressMonitor", result)

    def test_unrelated_system_fatal_does_not_hide_app_failure(self):
        text = "\n".join([
            log("FATAL EXCEPTION: main", pid=77, tag="AndroidRuntime"),
            log("Process: com.google.android.apps.nexuslauncher, PID: 77", pid=77, tag="AndroidRuntime"),
            log("java.lang.VerifyError: Verifier rejected class com.other.Class", pid=77, tag="AndroidRuntime"),
            log("SERVICE_BOOTSTRAP_FAILED_6516  type=VerifyError msg=app_boot_failed", tag="AATE.FORENSIC"),
            log("\tat com.other.Class.run(Class.java:4)", pid=77, tag="AndroidRuntime"),
            log("\tat com.lifecyclebot.engine.BotService.bootstrap(BotService.kt:4)"),
        ])
        result = failure_excerpt(text)
        self.assertTrue(result.startswith(log("SERVICE_BOOTSTRAP_FAILED_6516  type=VerifyError msg=app_boot_failed", tag="AATE.FORENSIC")))
        self.assertIn("BotService.bootstrap", result)
        self.assertNotIn("com.other", result)
        self.assertNotIn("nexuslauncher", result)

    def test_fatal_exception_requires_matching_app_process(self):
        fatal = log("FATAL EXCEPTION: main", tag="AndroidRuntime")
        text = "\n".join([fatal, log("Process: com.lifecyclebot.aate, PID: 4949", tag="AndroidRuntime"),
                          log("\tat com.lifecyclebot.ui.MainActivity.onCreate(MainActivity.kt:5)", tag="AndroidRuntime")])
        self.assertIn("MainActivity.onCreate", failure_excerpt(text))
        self.assertEqual("", failure_excerpt(fatal + "\n" + log("Process: com.other, PID: 4949", tag="AndroidRuntime")))

    def test_output_is_bounded_by_characters_and_lines(self):
        text = log("Verifier rejected class com.lifecyclebot.engine.FinalDecisionGate: " + "x" * 10000)
        text += "\n" + "\n".join(log(f"\tat com.lifecyclebot.Test.frame{i}(Test.kt:{i})") for i in range(100))
        self.assertLessEqual(len(failure_excerpt(text, max_chars=300)), 300)
        self.assertLessEqual(len(failure_excerpt(text, max_lines=2).splitlines()), 2)
        self.assertEqual("", failure_excerpt(text, max_chars=0))

    def test_no_match_and_system_noise_have_no_excerpt(self):
        for text in ("", "SERVICE_BOOTSTRAP_READY_6516", "ordinary log",
                     log("java.lang.VerifyError: Verifier rejected class com.android.System", pid=77),
                     "START_BLOCKED_SERVICE_BOOTSTRAP_FAILED_6516 old=true"):
            self.assertEqual("", failure_excerpt(text))


if __name__ == "__main__":
    unittest.main()
