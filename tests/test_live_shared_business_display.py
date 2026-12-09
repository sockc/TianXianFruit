"""Display-first contract: the normal business list is not a second ledger writer."""
from pathlib import Path
import unittest

ROOT=Path(__file__).resolve().parents[1]
UI=ROOT/"app/src/main/java/com/tianxian/fruit/ui"
LIVE=(UI/"LiveSharedBusiness.kt").read_text()
APP=(UI/"AppUi.kt").read_text()

class LiveSharedDisplay(unittest.TestCase):
    def test_live_read_is_independent_of_posting_and_finance(self):
        self.assertIn("client.businessDay(g,day).rows", LIVE)
        self.assertIn('it.state=="ACTIVE"', LIVE)
        self.assertIn("it.recipient==client.book", LIVE)
        for forbidden in ("postingPreview(", "readOwnSummary(", "backgroundPage(", "backgroundAdmission(", "commitSharedEdit(", "AppDatabase"):
            self.assertNotIn(forbidden, LIVE)

    def test_normal_list_shows_live_only_rows_and_existing_position_rows(self):
        self.assertIn("todayRecords.isNotEmpty() || liveShared.rows.isNotEmpty()",APP)
        self.assertIn("items(liveWithoutLocal",APP)
        self.assertIn("liveShared.at(localBusinessStoreKeys[record.id].orEmpty()).forEach",APP)
        self.assertIn("rememberLiveSharedBusiness(cloudSyncManager.session(), currentBook, date, dataVersion)",APP)

    def test_exact_identity_and_no_double_add(self):
        self.assertIn("it.sourceBook to it.originalId",LIVE)
        self.assertIn("it.targetStore == store",LIVE)
        self.assertIn("it.targetStore !in stores",LIVE)
        self.assertIn('money(todayRecords.sumOf { it.revenue })',APP)
        self.assertNotIn("todayRecords + liveShared",APP)

    def test_refresh_scoped_and_development_release_fenced(self):
        self.assertIn("remember(client,day)",LIVE)
        self.assertIn("LaunchedEffect(client,day,dataVersion)",LIVE)
        self.assertIn("delay(30_000L)",LIVE)
        self.assertIn("LiveSharedBusinessState(error=true)",LIVE)
        self.assertIn("!startsWith(github.ref, 'refs/heads/dev/')",(ROOT/".github/workflows/build-apk.yml").read_text())

if __name__=="__main__":
    unittest.main()
