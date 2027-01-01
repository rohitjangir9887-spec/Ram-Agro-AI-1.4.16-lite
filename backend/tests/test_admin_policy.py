import unittest
from dataclasses import replace, FrozenInstanceError
from backend.admin_policy import Actor, Role, ConfigStaging, Config, Denied, Conflict, TOOLS

NOW = 50
def actor(role, subject=None, tenant="stage-a"):
    return Actor(subject or role.value, tenant, role, True, NOW + 1000)

def raw(text="Welcome", expires=NOW + 300):
    return {"schemaVersion":1,"minClientVersion":5,"expiresAt":expires,"toolOrder":list(TOOLS),
            "banner":{"hi":"नमस्ते","en":text},"icon":"leaf"}

class StagingConfigTests(unittest.TestCase):
    def setUp(self):
        self.stage=ConfigStaging("stage-a")
        self.owner=actor(Role.OWNER)
        self.editor=actor(Role.EDITOR)
        self.reviewer=actor(Role.REVIEWER)

    def publish(self, base=0, message="Welcome"):
        d=self.stage.draft(self.editor,raw(message),base,NOW)
        self.stage.approve(self.reviewer,d.id,NOW)
        return self.stage.publish(self.owner,d.id,NOW)

    def test_deny_non_admin_cross_tenant_expired_revoked_or_no_mfa(self):
        for a in (actor(Role.SUPPORT), actor(Role.ANALYST), actor(Role.OWNER,tenant="stage-b"),
                  replace(self.owner,mfa_verified=False),replace(self.owner,revoked=True),
                  replace(self.owner,expires_at=NOW),replace(self.owner,role="owner")):
            with self.subTest(a=a):
                with self.assertRaises(Denied): self.stage.draft(a,raw(),0,NOW)
        self.assertIsNone(self.stage.farmer_config("hi",NOW))

    def test_preview_is_admin_only_and_not_published(self):
        d=self.stage.draft(self.editor,raw(),0,NOW)
        self.assertEqual(self.stage.preview(self.reviewer,d.id,"hi",NOW)["banner"],"नमस्ते")
        self.assertIsNone(self.stage.farmer_config("hi",NOW))
        with self.assertRaises(Denied): self.stage.preview(actor(Role.SUPPORT),d.id,"hi",NOW)
        with self.assertRaises(Conflict): self.stage.preview(self.owner,True,"hi",NOW)

    def test_roles_review_and_publish_separated(self):
        d=self.stage.draft(self.editor,raw(),0,NOW)
        with self.assertRaises(Denied): self.stage.approve(self.owner,d.id,NOW)
        with self.assertRaises(Denied): self.stage.approve(actor(Role.REVIEWER,subject=self.editor.subject),d.id,NOW)
        with self.assertRaises(Conflict): self.stage.publish(self.owner,d.id,NOW)
        self.stage.approve(self.reviewer,d.id,NOW)
        with self.assertRaises(Denied): self.stage.publish(self.editor,d.id,NOW)
        with self.assertRaises(Denied): self.stage.publish(actor(Role.OWNER,subject=self.reviewer.subject),d.id,NOW)
        self.assertEqual(self.stage.publish(self.owner,d.id,NOW),1)

    def test_strict_schema_and_approved_options(self):
        cases=[dict(raw(),providerModel="bad"),dict(raw(),apiKey="bad"),dict(raw(),script="bad"),
               dict(raw(),schemaVersion=True),dict(raw(),toolOrder=list(TOOLS)+["debug"]),
               dict(raw(),icon="external"),dict(raw(),banner={"hi":"<script>","en":"valid"}),
               dict(raw(),banner={"hi":"ok","en":"nvapi-fake"}),dict(raw(),expiresAt=NOW),dict(raw(),toolOrder=[TOOLS[0]]*len(TOOLS))]
        for bad in cases:
            with self.subTest(bad=bad):
                with self.assertRaises(ValueError): Config.parse(bad,NOW)
        self.assertIsNone(self.stage.farmer_config("en",NOW))

    def test_stale_draft_and_replay_denied(self):
        a=self.stage.draft(self.editor, raw(),0,NOW)
        b=self.stage.draft(self.editor, raw("other"),0,NOW)
        self.stage.approve(self.reviewer,a.id,NOW)
        self.stage.approve(self.reviewer,b.id,NOW)
        self.stage.publish(self.owner,a.id,NOW)
        with self.assertRaises(Conflict): self.stage.publish(self.owner,b.id,NOW)
        with self.assertRaises(Conflict): self.stage.publish(self.owner,a.id,NOW)

    def test_capacity_failure_preserves_audit_and_revision(self):
        self.stage = ConfigStaging("stage-a", max_drafts=1, max_events=2)
        draft = self.stage.draft(self.editor, raw(), 0, NOW)
        with self.assertRaises(Conflict): self.stage.draft(self.editor, raw(), 0, NOW)
        self.stage.approve(self.reviewer, draft.id, NOW)
        with self.assertRaises(Conflict): self.stage.publish(self.owner, draft.id, NOW)
        self.assertIsNone(self.stage.farmer_config("en", NOW))
        self.assertEqual(len(self.stage.audit(self.owner, NOW)), 2)

    def test_public_payload_and_etag_no_metadata_and_expiry(self):
        self.publish()
        hi,etag=self.stage.farmer_config("hi",NOW)
        self.assertEqual(set(hi), {"schemaVersion","minClientVersion","expiresAt","locale","toolOrder","banner","icon","configVersion"})
        self.assertEqual(hi["banner"],"नमस्ते")
        self.assertEqual(etag,self.stage.farmer_config("hi",NOW)[1])
        self.assertNotEqual(etag,self.stage.farmer_config("en",NOW)[1])
        hi["toolOrder"].clear()
        self.assertEqual(len(self.stage.farmer_config("hi",NOW)[0]["toolOrder"]),len(TOOLS))
        self.assertIsNone(self.stage.farmer_config("hi",NOW+300))

    def test_rollback_creates_new_revision_and_audit_is_immutable(self):
        self.publish(message="first"); self.publish(base=1,message="second")
        with self.assertRaises(Denied): self.stage.rollback(self.editor,1,2,NOW+300,NOW)
        with self.assertRaises(Conflict): self.stage.rollback(self.owner,1,1,NOW+300,NOW)
        self.assertEqual(self.stage.rollback(self.owner,1,2,NOW+400,NOW),3)
        self.assertEqual(self.stage.farmer_config("en",NOW)[0]["banner"],"first")
        events=self.stage.audit(self.owner,NOW)
        self.assertEqual(events[-1].action,"rollback")
        self.assertEqual(events[-1].source_revision,1)
        self.assertEqual(self.stage.farmer_config("en",NOW)[0]["configVersion"],3)
        self.assertEqual(len(events),7)
        with self.assertRaises(FrozenInstanceError): events[-1].action="tampered"
        with self.assertRaises(Denied): self.stage.audit(actor(Role.SUPPORT),NOW)

if __name__ == "__main__": unittest.main()
