"""Regression checks for wrong-workspace and stale-index answers, without running the vendor."""
import fcntl
import importlib.util
import io
import json
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

SPEC = importlib.util.spec_from_file_location("fresh_context", Path(__file__).with_name("repository_context.py"))
context = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(context)


class ContextFreshnessTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.repo = self.root / "repo"
        self.repo.mkdir()
        subprocess.run(["git", "init", "-q", str(self.repo)], check=True)
        self.source = self.repo / "source.java"
        self.source.write_text("original")
        subprocess.run(["git", "-C", str(self.repo), "add", "."], check=True)
        subprocess.run(["git", "-C", str(self.repo), "-c", "user.name=Fixture", "-c", "user.email=fixture@example.invalid", "commit", "-qm", "initial"], check=True)
        self.cache = self.root / "cache"
        self.cache.mkdir()
        self.addCleanup(patch.stopall)
        patch.object(context, "IMPLEMENTATION", self.repo).start()
        patch.object(context, "cache_directory", return_value=self.cache).start()
        patch.object(context, "validate_installation").start()

    def vendor(self, *, changed=False, failed=False):
        source = self.source
        class Session:
            def __init__(self, **unused): pass
            def __enter__(self): return self
            def __exit__(self, *args): pass
            def call(self, name, arguments):
                if name == "index_repository":
                    if changed: source.write_text("changed during scan")
                    return {"status": "error" if failed else "indexed"}
                if name == "index_status": return {"status": "ready", "project": context.project_id()}
                if changed: source.write_text("changed during graph read")
                return {"results": ["old graph data"]}
        return Session

    def test_incomplete_or_racing_index_cannot_certify_newer_bytes(self):
        for changed, failed in [(True, False), (False, True)]:
            self.source.write_text("original")
            with patch.object(context, "VendorSession", self.vendor(changed=changed, failed=failed)):
                result = context.index()
            self.assertIn(result["state"], {"stale", "partial"})
            self.assertFalse(context.index_state_path().exists())

    def test_queries_keep_labelled_hints_without_reindexing_and_explicit_refresh_updates(self):
        with patch.object(context, "VendorSession", self.vendor()):
            self.assertEqual("ready", context.index()["state"])
        with patch.object(context, "VendorSession", self.vendor(changed=True)):
            result = context.bounded_graph("search", "source")
        self.assertEqual("stale", result["state"])
        self.assertIn("graph", result)
        self.assertIn("semantic", result)
        self.assertNotEqual(context.worktree_fingerprint(), result["context"]["indexed_fingerprint"])
        with patch.object(context, "VendorSession", self.vendor()) as vendor:
            original_call = vendor.call
            calls = []
            def call(session, name, args):
                calls.append((name, args))
                return original_call(session, name, args)
            with patch.object(vendor, "call", call):
                self.assertEqual("stale", context.bounded_graph("search", "similar process")["state"])
                self.assertIn("related", context.bounded_graph("trace", "source.resume").keys())
            self.assertTrue(any(args.get("edge_types") == ["SIMILAR_TO", "SEMANTICALLY_RELATED"] for name, args in calls))
            self.assertFalse(any(name == "index_repository" for name, args in calls))
            self.assertTrue(any(args.get("semantic_query") == ["similar", "process"] for name, args in calls))
            self.assertEqual("ready", context.index()["state"])
            self.assertEqual(context.worktree_fingerprint(), json.loads(context.index_state_path().read_text())["worktree_fingerprint"])

    def test_failed_refresh_cannot_reuse_an_old_ready_receipt(self):
        with patch.object(context, "VendorSession", self.vendor()):
            self.assertEqual("ready", context.index()["state"])
        with patch.object(context, "VendorSession", self.vendor(failed=True)):
            self.assertEqual("partial", context.index()["state"])
        self.assertNotEqual("ready", context.state()["state"])
        self.assertTrue(context.state()["graph_available"])
        with patch.object(context, "VendorSession", self.vendor()):
            self.assertEqual("partial", context.bounded_graph("search", "source")["state"])

    def test_partial_parse_is_not_a_reason_to_reindex_unchanged_content(self):
        with patch.object(context, "VendorSession", self.vendor()):
            context.index()
        receipt = json.loads(context.index_state_path().read_text())
        receipt["vendor_status"]["parse_partial"] = {"count": 1, "files": ["build.gradle"]}
        context.index_state_path().write_text(json.dumps(receipt))
        current = context.state()
        self.assertEqual("partial", current["state"])
        self.assertTrue(current["content_current"])
        self.assertFalse(current["refresh_required"])
        self.source.write_text("new code")
        self.assertEqual("stale", context.state()["state"])
        self.assertTrue(context.state()["refresh_required"])

    def test_failed_tool_reply_keeps_the_request_id_instead_of_hanging_its_client(self):
        request = {"jsonrpc": "2.0", "id": 42, "method": "tools/call", "params": {"name": "pm_context_index"}}
        output = io.StringIO()
        with patch.object(context.sys, "stdin", io.StringIO(json.dumps(request) + "\n")), patch.object(context.sys, "stdout", output), patch.object(context, "mcp_response", side_effect=context.ContextError("vendor failed")):
            context.serve()
        response = json.loads(output.getvalue())
        self.assertEqual(42, response["id"])
        self.assertEqual("vendor failed", response["error"]["message"])

    def test_a_second_index_writer_is_busy_instead_of_running_another_vendor(self):
        with (self.cache / "index.lock").open("a") as lock:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            with patch.object(context, "VendorSession") as vendor:
                self.assertEqual("busy", context.index()["state"])
                vendor.assert_not_called()

    def test_staging_and_commit_do_not_invalidate_identical_content(self):
        self.source.write_text("edited source")
        before = context.worktree_fingerprint()
        subprocess.run(["git", "-C", str(self.repo), "add", "."], check=True)
        self.assertEqual(before, context.worktree_fingerprint())
        subprocess.run(["git", "-C", str(self.repo), "-c", "user.name=Fixture", "-c", "user.email=fixture@example.invalid", "commit", "-qm", "edit"], check=True)
        self.assertEqual(before, context.worktree_fingerprint())
        self.source.unlink()
        deleted = context.worktree_fingerprint()
        subprocess.run(["git", "-C", str(self.repo), "add", "."], check=True)
        self.assertEqual(deleted, context.worktree_fingerprint())

    def test_active_ledger_switches_scope_and_cache_and_missing_selector_fails(self):
        governance = self.root / "governance"
        governance.mkdir()
        ledger = governance / "CONTINUITY.md"
        other = self.repo / "nested"
        for root in [self.repo, other]:
            links = root / "tools/engineering/context/cross_links.yml"
            links.parent.mkdir(parents=True, exist_ok=True)
            links.write_text("schema_version: 1")
        with patch.object(context, "GOVERNANCE", governance), patch.object(context, "CROSS_LINKS"):
            ledger.write_text("Implementation: " + str(self.repo))
            context.activate_workspace()
            first = context.project_id()
            ledger.write_text("Implementation: " + str(other))
            context.activate_workspace()
            self.assertEqual(other, context.IMPLEMENTATION)
            self.assertNotEqual(first, context.project_id())
            ledger.write_text("No declared active implementation")
            with self.assertRaisesRegex(context.ContextError, "exactly one"):
                context.activate_workspace()


if __name__ == "__main__": unittest.main()
