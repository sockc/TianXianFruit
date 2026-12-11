"""V110 client safety source regression; actual JVM/PG acceptance is separate."""
from pathlib import Path
import unittest
C=(Path(__file__).resolve().parents[1]/"app/src/main/java/com/tianxian/fruit/sync/CloudSyncManager.kt").read_text()

class AdjacentReadbackTests(unittest.TestCase):
    def test_scoped_date_key(self):
        self.assertIn('adjacentReadbackKey(expected:CloudSession,bookId:String,day:String)',C)
        self.assertIn('adjacentReadbackKey(expected,book.id,s.day)',C)
        self.assertIn('adjacentReadbackKey(current,book.id,day)',C)
        self.assertIn('check(adjacentReadbackPrefs.getString(key,null)==null)',C)
    def test_marker_precedes_request_and_no_replay(self):
        commit=C.split('internal fun commitReferenceAdjacentNight(',1)[1].split('private fun dispatchBusinessReferenceV108(',1)[0]
        self.assertLess(commit.index('marker.toString()'),commit.index('SharedBusinessAdjacentNightV110.COMMIT'))
        self.assertEqual(commit.count('SharedBusinessAdjacentNightV110.COMMIT'),1)
        self.assertIn('finally {',commit)
        self.assertIn('scheduleReferenceReadbackV109(expected,book,db)',commit)
        recovery=C.split('private fun recoverAdjacentNightReadback(',1)[1].split('// V110 adjacent managed-own',1)[0]
        self.assertNotIn('COMMIT',recovery)
        self.assertIn('previewReferenceAdjacentNight',recovery)
        self.assertIn('matchesLocalMorning',recovery)
        self.assertIn('requireAdjacentVersions(db,preview)',recovery)
    def test_old_status_retained(self):
        self.assertIn('listOf(message, customerSyncNote, referenceCopyNote) + adjacentNightNote',C)
if __name__=="__main__": unittest.main()
