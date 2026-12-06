import struct
import unittest

from analyze_art_cpu_trace9306 import TraceFormatError, analyze_bytes


def trace(records, version=3, clock="dual", overflow=False):
    size = 14 if clock == "dual" else 10
    header = (f"*version\n{version}\ndata-file-overflow={str(overflow).lower()}\nclock={clock}\n"
              f"elapsed-time-usec=300\nnum-method-calls={len(records)}\n*threads\n1\tworker-one\n2\tworker-two\n"
              "*methods\n0x4\tjava/lang/Thread\trun\t()V\tThread.java\t1\n"
              "0x8\tcom/lifecyclebot/engine/Toolkit\trefresh\t()V\tToolkit.kt\t2\n"
              "0xc\tcom/lifecyclebot/engine/Store\tread\t()V\tStore.kt\t3\n"
              "0x10\tcom/lifecyclebot/engine/Costs\tprice\t()V\tCosts.kt\t4\n*end\n").encode()
    binary = struct.pack("<IHHQ", 0x574F4C53, version, 32, 1234)
    if version == 3:
        binary += struct.pack("<H", size)
    binary += bytes(32 - len(binary))
    for tid, method, action, cpu, wall in records:
        binary += struct.pack("<HII", tid, method | action, wall if clock == "wall" else cpu)
        if clock == "dual":
            binary += struct.pack("<I", wall)
    return header + binary


class ArtCpuTraceTest(unittest.TestCase):
    def test_dual_clock_joins_owner_to_leaf_without_counting_wait_as_cpu(self):
        records = [(1, 4, 0, 0, 0), (1, 8, 0, 0, 0), (2, 4, 0, 0, 10),
                   (1, 12, 0, 10, 20), (2, 16, 0, 20, 50), (2, 16, 1, 50, 200),
                   (1, 12, 1, 110, 220), (1, 8, 1, 140, 260), (1, 4, 1, 140, 260),
                   (2, 4, 1, 60, 300)]
        result = analyze_bytes(trace(records))
        self.assertEqual(200, result["recorded_weight_us"])
        self.assertEqual(300, result["observed_wall_span_us"])
        self.assertEqual(30, result["weight_without_app_frame_us"])
        joined = result["joined_app_paths"][0]
        self.assertEqual("com.lifecyclebot.engine.Toolkit.refresh()V", joined["owner"])
        self.assertEqual("com.lifecyclebot.engine.Store.read()V", joined["top_app"])
        self.assertEqual(100, joined["weight_us"])
        self.assertEqual(50.0, joined["share_of_recorded_weight_pct"])
        self.assertEqual(0, result["open_stack_frames_at_end"])

    def test_wall_only_cannot_claim_cpu(self):
        result = analyze_bytes(trace([(1, 8, 0, 0, 0), (1, 8, 1, 1, 100)], clock="wall"))
        self.assertEqual("sampled_wall_interval_us", result["weight_metric"])
        self.assertEqual(100, result["recorded_weight_us"])

    def test_version_two_thread_cpu_layout_and_unroll(self):
        result = analyze_bytes(trace([(1, 8, 0, 0, 0), (1, 8, 2, 42, 0)], version=2, clock="thread-cpu"))
        self.assertEqual(42, result["recorded_weight_us"])
        self.assertEqual(1, result["unroll_records"])
        self.assertIsNone(result["observed_wall_span_us"])

    def test_overflow_is_partial_and_no_tail_time_is_invented(self):
        result = analyze_bytes(trace([(1, 8, 0, 20, 20), (1, 12, 0, 50, 50)], overflow=True))
        self.assertTrue(result["partial_capture"])
        self.assertEqual(30, result["recorded_weight_us"])
        self.assertEqual(2, result["open_stack_frames_at_end"])

    def test_truncation_and_declared_count_mismatch_fail(self):
        sample = trace([(1, 8, 0, 0, 0)])
        with self.assertRaisesRegex(TraceFormatError, "truncated|misaligned"):
            analyze_bytes(sample[:-1])
        with self.assertRaisesRegex(TraceFormatError, "count mismatch"):
            analyze_bytes(sample.replace(b"num-method-calls=1", b"num-method-calls=2"))

    def test_unknown_method_action_and_broken_stack_fail(self):
        for records in ([(1, 20, 0, 0, 0)], [(1, 8, 3, 0, 0)],
                        [(1, 8, 0, 0, 0), (1, 12, 1, 10, 10)]):
            with self.assertRaises(TraceFormatError):
                analyze_bytes(trace(records))

    def test_streaming_unknown_version_and_clock_fail(self):
        for sample in (b"SLOW", trace([], version=4), trace([]).replace(b"clock=dual", b"clock=unknown")):
            with self.assertRaises(TraceFormatError):
                analyze_bytes(sample)


if __name__ == "__main__":
    unittest.main()
