import unittest, xml.etree.ElementTree as ET
from package import patch, NAME
class TestPatch(unittest.TestCase):
    def test_preserves_other_effects_and_adds_three_sources(self):
        xml=b'<audio_effects_conf xmlns="http://schemas.android.com/audio/audio_effects_conf/v2_0"><libraries><library name="vendor" path="vendor.so"/></libraries><effects><effect name="aec" library="vendor" uuid="old"/></effects><preprocess><stream type="voice_communication"><apply effect="aec"/></stream></preprocess></audio_effects_conf>'
        result=patch(xml)
        root=ET.fromstring(result); ns={"a":"http://schemas.android.com/audio/audio_effects_conf/v2_0"}
        self.assertEqual(len(root.findall(".//a:apply[@effect='"+NAME+"']",ns)),3)
        self.assertEqual(len(root.findall(".//a:apply[@effect='aec']",ns)),1)
        with self.assertRaises(ValueError): patch(result)
    def test_reject_nonlegacy(self):
        with self.assertRaises(ValueError): patch(b"<audio_effects_config/>")
if __name__=="__main__": unittest.main()
