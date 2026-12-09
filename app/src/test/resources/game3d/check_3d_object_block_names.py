"""Cheap source/resource contract check; does not claim to render the Android block."""
from pathlib import Path
from xml.etree import ElementTree

src = Path(__file__).resolve().parents[3] / "main"
java = src / "java/pro/sketchware"
screen = (java / "activities/game3d/Game3DNativeBlocksActivity.java").read_text()
menu = (java / "editor/BlockMenuItem.java").read_text()
catalog = (java / "activities/game3d/Game3DBlockCatalog.java").read_text()

assert 'if ("game3dObject".equals(var1)) return "";' in menu, (
    "The native dropdown must not expose its internal 3D type token."
)
assert 'getString(R.string.game_3d_block_select_object)' in screen
assert 'display = acceptsObject(def.op(), id) ? objectNames.get(id) : "Objeto indisponível"' in screen
assert 'menu.setArgValue(display);' in screen and 'menu.U = value;' in screen
assert 'OBJECT_ID("%m.game3dObject", "", null)' in catalog, "Do not change the spec or select an ID by default."

xml_path = src / "res/values/game_3d_block_strings.xml"
strings = {row.attrib["name"]: row.text for row in ElementTree.parse(xml_path).getroot()}
assert strings["game_3d_block_select_object"] == "Selecionar objeto"
assert strings["game_3d_block_select_object"].casefold() != "objeto"

assert 'Game3DBlockCatalog.acceptsObjectShape(op, objectShapes.get(id))' in screen
assert '.filter(id -> acceptsObject(def.op(), id))' in screen
assert '!acceptsObject(def.op(), Integer.parseInt(value))' in screen
assert 'case "hud_joystick" -> "Selecionar joystick"' in screen
assert 'case "hud_button" -> "Selecionar botão"' in screen
assert 'case "character" -> "Selecionar personagem"' in screen
palette = screen.split("private void showCategory(int index)", 1)[1].split("private String spoken", 1)[0]
assert "applyDefaults(template, def);\n            template.k();" in palette, (
    "Palette: call native child placement after widening the typed selection label."
)
assert "pane.getRoot().k();" in screen, "The event builder retains its normal native layout pass."
print("PASS: 3D object dropdown hides its token, distinguishes no selection and preserves explicit typed IDs.")
