import json
import unittest
from datetime import datetime, timezone
from uuid import UUID
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "server-tools/shared-inventory"))
from binding import owner_pairs, operating_day

B,U,C,V=[str(UUID(int=n)) for n in range(1,5)]

class BindingTests(unittest.TestCase):
    def test_strict_config(self):
        self.assertEqual(owner_pairs(json.dumps({B:U,C:V})),{B:U,C:V})
        self.assertEqual(owner_pairs("{}"),{})
        for raw in ("",None,"no","[]","null",'{"'+B+'":"'+U+'","'+B+'":"'+V+'"}',
                    json.dumps({B:U,C:None}), json.dumps({B:U.upper()+"x"}), json.dumps({B:1}),
                    json.dumps({B.replace("-",""):U}), json.dumps({str(UUID(int=i)):U for i in range(65)})):
            self.assertEqual(owner_pairs(raw),{},raw)

    def test_0500_shanghai_boundary(self):
        self.assertEqual(operating_day(datetime(2026,12,16,20,59,59,tzinfo=timezone.utc)),"2026-12-16")
        self.assertEqual(operating_day(datetime(2026,12,16,21,0,0,tzinfo=timezone.utc)),"2026-12-17")
        with self.assertRaises(ValueError):
            operating_day(datetime(2026,12,17,5,0))

if __name__=="__main__":
    unittest.main()
