import unittest
from bridge import handle,TOOLS
def req(method,params=None):
    return {"jsonrpc":"2.0","id":1,"method":method,"params":params or {}}
class BridgeTests(unittest.TestCase):
    def test_initialize(self):
        self.assertEqual(handle(req("initialize",{"protocolVersion":"2025-11-25"}))["result"]["protocolVersion"],"2025-11-25")
    def test_notifications(self):
        self.assertIsNone(handle({"jsonrpc":"2.0","method":"notifications/initialized"}))
    def test_list(self):
        self.assertEqual(len(handle(req("tools/list"))["result"]["tools"]),7)
    def test_call(self):
        r=handle(req("tools/call",{"name":"status"}),lambda n,a:{"mode":"read_only"})
        self.assertFalse(r["result"]["isError"])
    def test_denied(self):
        r=handle(req("tools/call",{"name":"create_item","arguments":{"kind":"goal","title":"Teste"}}),lambda n,a:{"error":"read only"})
        self.assertTrue(r["result"]["isError"])
    def test_bad_schema(self):
        self.assertEqual(handle(req("tools/call",{"name":"set_done","arguments":{"id":"x","done":"true"}}))["error"]["code"],-32602)
    def test_unknown(self):
        self.assertEqual(handle(req("tools/call",{"name":"delete_item"}))["error"]["code"],-32602)
if __name__=="__main__":
    unittest.main()
