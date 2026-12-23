import copy, json, pathlib, subprocess, sys, tempfile, unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import verify_mandatory_repairs as v


class RepairRegister(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(); self.root = pathlib.Path(self.tmp.name)
        self.git("init", "-q")
        self.write("a.kt", "0"); self.write("t.kt", "0"); self.write("note.md", "0"); self.first = self.commit()
        self.write("a.kt", "1"); self.code = self.commit()
        self.write("note.md", "1"); self.doc = self.commit()
        row = lambda i: dict(id=i, priority="P0", status="OPEN", root_cause=None, **{k: [] for k in v.LISTS})
        self.data = {"repairs": [row(i) for i in v.IDS]}

    def tearDown(self): self.tmp.cleanup()
    def git(self, *a): return subprocess.run(["git", "-C", str(self.root), "-c", "user.name=t", "-c", "user.email=t@t", *a], check=True, capture_output=True, text=True).stdout.strip()
    def write(self, f, s): (self.root / f).write_text(s)
    def commit(self): self.git("add", "-A"); self.git("commit", "-qm", "x"); return self.git("rev-parse", "HEAD")
    def errs(self, data=None, **k): return v.check(data or self.data, root=self.root, **k)

    def verified(self, **k):
        d = copy.deepcopy(self.data)
        d["repairs"][0].update(dict(status="VERIFIED", root_cause="why", affected_files=["a.kt"], implementation_commits=[self.code],
            regression_tests=["t.kt"], acceptance_evidence=[dict(kind="test_run", before="b", after="a", commit=self.doc)]), **k)
        return d

    def test_open_register_is_whole_but_not_a_release(self):
        self.assertEqual([], self.errs())
        self.assertEqual(45, len(self.errs(release=True)))

    def test_a_missing_or_repeated_id_fails(self):
        d = copy.deepcopy(self.data); d["repairs"][3] = copy.deepcopy(d["repairs"][4])
        self.assertEqual(2, len(self.errs(d)))

    def test_a_status_alone_is_not_verification(self):
        d = copy.deepcopy(self.data); d["repairs"][0]["status"] = "VERIFIED"
        self.assertTrue(self.errs(d))
        self.assertEqual([], self.errs(self.verified()))

    def test_each_missing_proof_fails(self):
        for change in (dict(root_cause=None), dict(implementation_commits=[]), dict(implementation_commits=[self.doc]),
                       dict(implementation_commits=["deadbeef"]), dict(regression_tests=["gone.kt"]), dict(affected_files=["note.md"]),
                       dict(acceptance_evidence=[]), dict(acceptance_evidence=["it works"]), dict(remaining_blockers=["left"]),
                       dict(acceptance_evidence=[dict(kind="test_run", before="b", after="a", commit=self.first)])):
            self.assertTrue(self.errs(self.verified(**change)), change)

    def test_a_named_test_must_have_passed(self):
        self.assertEqual([], self.errs(self.verified(), passed={"t": True}))
        self.assertTrue(self.errs(self.verified(), passed={"t": False}))
        self.assertTrue(self.errs(self.verified(), passed={}))

    def test_a_test_cannot_be_dropped(self):
        d = copy.deepcopy(self.data)
        self.assertTrue(self.errs(d, base=self.verified()))

    def test_the_repositorys_own_register(self):
        self.assertEqual([], v.check(json.loads((v.ROOT / v.REGISTER).read_text())))


if __name__ == "__main__":
    unittest.main()
