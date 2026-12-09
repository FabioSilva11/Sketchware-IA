extends SceneTree

const Graph = preload("res://game3d/scene_graph.gd")

func _initialize() -> void:
	var fixtures: Variant = JSON.parse_string(FileAccess.get_file_as_string("res://hud_schema_fixtures.json"))
	if not fixtures is Array or fixtures.size() < 30:
		return _fail("Missing Java-generated HUD schema fixtures.")
	for fixture: Dictionary in fixtures:
		var graph := Graph.new()
		var accepted := graph.from_json(JSON.stringify(fixture.scene))
		if accepted != fixture.expected:
			return _fail("%s; Godot accepted=%s" % [fixture.label, accepted])
		if accepted and not Graph.new().from_json(graph.to_json()):
			return _fail("Godot reserialization is invalid: %s" % fixture.label)
	var graph := Graph.new()
	var hud := graph.add_object("hud_button")
	if hud <= 0 or graph.add_object("hud_button") != 0 or graph.set_transform(hud, Vector3.RIGHT, Vector3.ZERO, Vector3.ONE):
		return _fail("Godot graph APIs must enforce singleton and identity transform rules.")
	if not graph.update_object(hud, {"name": "Botão de ação", "visible": false}):
		return _fail("HUD metadata must remain editable.")
	if graph.to_legacy() != null:
		return _fail("HUD scenes must not be silently converted to a legacy format.")
	print("PASS: %d matching Java/Godot scene/program fixtures, plus Godot object edit rules." % fixtures.size())
	quit(0)

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
