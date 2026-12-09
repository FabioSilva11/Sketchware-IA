"""Static contract for the cold Android launch window; on-device test still required."""
from pathlib import Path
import xml.etree.ElementTree as ET

base = Path("app/src/main")
android = "{http://schemas.android.com/apk/res/android}"
doc = ET.parse(base / "AndroidManifest.xml")
preview = next(a for a in doc.findall("./application/activity")
               if a.get(android + "name", "").endswith(".Game3DPreviewActivity"))
assert preview.get(android + "process") == ":game3d_preview"
assert preview.get(android + "exported") == "false"
assert preview.get(android + "theme") == "@style/Theme.SketchwarePro.Game3DPreview", "cold start must use preview-specific window"
styles = ET.parse(base / "res/values/themes.xml")
style = styles.find("./style[@name='Theme.SketchwarePro.Game3DPreview']")
fields = {row.get("name"): row.text for row in style.findall("item")}
assert fields["android:windowFullscreen"] == "true"
assert fields["android:windowNoTitle"] == "true"
assert fields["android:windowBackground"] == "@android:color/black"
print("PASS: dedicated Android preview activity with full-screen cold-launch theme.")
