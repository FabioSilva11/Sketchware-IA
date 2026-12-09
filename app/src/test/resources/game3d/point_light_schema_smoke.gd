extends SceneTree

const Graph = preload("res://game3d/scene_graph.gd")

func _initialize() -> void:
	var graph := Graph.new()
	var id := graph.add_object_at("point_light", Vector3(2, 1, -4))
	var light := graph.get_object(id)
	if id == 0 or light.name != "Luz pontual" or not light.active or not light.visible or not is_equal_approx(light.position[1], 2.8) or light.point_light != {"color": "#FFFFFF", "energy": 1.4, "range": 6.0}:
		return _fail("Point light must be placed above ground with functional defaults.")
	var cube := graph.add_object("cube")
	if graph.update_object(id, {"parent_id": cube}) or graph.update_object(cube, {"parent_id": id}) or graph.update_object(id, {"scale": [1.0, 2.0, 1.0]}):
		return _fail("Point light must be a root leaf with unit scale.")
	var before := graph.snapshot()
	for invalid: float in [INF, -INF, NAN]:
		for field: String in ["energy", "range"]:
			var invalid_settings: Dictionary = light.point_light.duplicate()
			invalid_settings[field] = invalid
			if graph.update_object(id, {"point_light": invalid_settings}) or graph.snapshot() != before:
				return _fail("Nonfinite light settings must be rejected atomically.")
	var custom := {"color": "#fF002a", "energy": 4.0, "range": 0.25}
	if not graph.update_object(id, {"point_light": custom, "visible": false}):
		return _fail("Valid settings and visibility must be editable.")
	var after := graph.snapshot()
	if not graph.undo() or graph.snapshot() != before or not graph.redo() or graph.snapshot() != after:
		return _fail("Point light settings did not survive undo/redo.")
	var reopened := Graph.new()
	if not reopened.from_json(graph.to_json()) or reopened.snapshot() != after:
		return _fail("Point light metadata did not survive JSON save/reopen.")
	if not graph.set_program({"start": [{"op": "set_xyz", "args": [id, _number(4), _number(2), _number(3)]}]}):
		return _fail("Generic world movement must continue to accept a point light.")
	for i in range(3):
		if graph.add_object("point_light") == 0:
			return _fail("Scene must hold up to four point lights.")
	before = graph.snapshot()
	if graph.add_object("point_light") != 0 or graph.duplicate_object(id) != 0 or graph.snapshot() != before:
		return _fail("Cannot create a fifth light or mutate on rejection.")
	var path := "res://point-light-schema-fixtures.json"
	if FileAccess.file_exists(path):
		var fixtures: Variant = JSON.parse_string(FileAccess.get_file_as_string(path))
		if not fixtures is Array or fixtures.size() < 16:
			return _fail("Missing Java/Godot point light parity cases.")
		for fixture: Dictionary in fixtures:
			if Graph.new().load_snapshot(fixture.scene) != fixture.expected:
				return _fail("Point light parity disagreed with Java: " + fixture.label)
		print("PASS: %d shared Java/Godot point light fixtures." % fixtures.size())
	print("PASS: point light defaults, settings, save/reopen, undo/redo and four-light limit.")
	quit(0)

func _number(value: float) -> Dictionary:
	return {"op": "number", "args": [value]}

func _fail(error: String) -> void:
	printerr(error)
	quit(1)
