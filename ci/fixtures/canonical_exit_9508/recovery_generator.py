"""Exercise complete current/9507 mirror+recovery bodies with controlled authority transitions."""
from __future__ import annotations
import hashlib
from pathlib import Path

RECOVERY_9507_SHA = "30f72ea22de607ec945dfe70ece2c56dd2eafbc21540cbac1c18b31e56a97acf"
MIRROR_9507_SHA = "de7e9cf07678d54f8305e549d37de91b65edddadd9c7a5ce82ef10751f5b60e3"


def generate(source: Path, fixtures: Path, write, read, between) -> dict:
    text = read("com/lifecyclebot/engine/truth/ExecutorCanonicalMirror6442.kt")
    mirror = between(text, "    fun mirrorBuyFill(", "    /**\n     * V5.0.7807 — LIVE BUY COMMIT RECOVERY")
    recovery = between(text, "    @Synchronized\n    private fun recoverLiveBuyCommit7807(", "    fun abortBuy6485(")
    old_mirror = (fixtures / "MirrorBuyFill9507.kt.inc").read_text()
    old_recovery = (fixtures / "RecoveryLiveBuy9507.kt.inc").read_text()
    assert hashlib.sha256(old_mirror.encode()).hexdigest() == MIRROR_9507_SHA
    assert hashlib.sha256(old_recovery.encode()).hexdigest() == RECOVERY_9507_SHA
    boundary = (fixtures / "RecoveryBoundary.kt.inc").read_text()
    write("FullRecoveryHarness.kt", "package com.lifecyclebot.engine.truth\n" + boundary +
          "\nclass CurrentRecoveryMirrorHarness : RecoveryBoundary() {\n" + mirror + recovery + "\n}\n" +
          "\nclass LegacyFullRecoveryMirrorHarness : RecoveryBoundary() {\n" + old_mirror + old_recovery + "\n}\n")
    return {
        "canonical_members": (fixtures / "RecoveryCanonicalMembers.kt.inc").read_text(),
        "extra_paths": [fixtures / "ActualScopedRecoveryTest.kt"],
        "junit_classes": ["com.lifecyclebot.engine.truth.ActualScopedRecoveryTest"],
        "body_sha256": {"mirror": hashlib.sha256(mirror.encode()).hexdigest(),
                        "recovery": hashlib.sha256(recovery.encode()).hexdigest(),
                        "frozen_9507_recovery": RECOVERY_9507_SHA},
    }
