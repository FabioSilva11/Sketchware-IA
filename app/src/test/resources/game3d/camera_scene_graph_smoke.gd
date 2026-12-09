extends SceneTree

const Graph = preload("res://game3d/scene_graph.gd")

func _initialize() -> void:
	var graph := Graph.new()
	var anchor := graph.add_object_at("camera", Vector3(2, 1, -4))
	var lens := graph.get_object(anchor)
	if anchor <= 0 or lens.name != "Câmera" or not lens.active or lens.camera_preview or not lens.visible or lens.position != [2.0, 4.0, -4.0] or lens.rotation != [-18.0, 0.0, 0.0]:
		return _fail("A placed camera must start visible, enabled but not selected for preview, elevated and tilted.")
	var cube := graph.add_object_at("cube", Vector3.ZERO)
	if cube <= 0 or graph.add_object("camera") <= 0 or graph.add_object("cube", "", anchor) != 0:
		return _fail("Multiple root cameras must be allowed without children.")
	if not graph.update_object(anchor, {"camera_preview": true}):
		return _fail("Camera preview selection was rejected.")
	if graph.duplicate_object(anchor) != 0:
		return _fail("Camera duplication must remain protected.")
	if graph.update_object(anchor, {"parent_id": cube}) or graph.update_object(cube, {"parent_id": anchor}):
		return _fail("Camera cannot have a parent or children.")
	if not graph.set_transform(anchor, Vector3(4, 6, 8), Vector3(-25, 30, 0), Vector3.ONE):
		return _fail("Camera position and rotation must remain editable.")
	if not graph.update_object(anchor, {"active": true, "visible": false}):
		return _fail("Camera active/visible states must remain independent.")
	if not graph.set_program({"start": [{"op": "set_xyz", "args": [anchor, _number(4), _number(6), _number(8)]}]}):
		return _fail("Camera world-transform blocks must validate.")
	var saved := graph.snapshot()
	var opened := Graph.new()
	if not opened.from_json(graph.to_json()) or opened.snapshot() != saved:
		return _fail("Camera pose, flags and blocks changed on JSON reload.")
	var bad := saved.duplicate(true)
	bad.objects[0].scale = [1.0, 1.01, 1.0]
	if opened.load_snapshot(bad) or opened.snapshot() != saved:
		return _fail("Camera scale must be unit length and invalid loads must be atomic.")
	var fixture_path := "res://camera-schema-fixtures.json"
	if FileAccess.file_exists(fixture_path):
		var fixtures: Variant = JSON.parse_string(FileAccess.get_file_as_string(fixture_path))
		if not fixtures is Array or fixtures.size() < 8:
			return _fail("Missing Java/Godot parity cases.")
		for fixture: Dictionary in fixtures:
			var tested := Graph.new()
			if tested.load_snapshot(fixture.scene) != fixture.expected:
				return _fail("Camera parity case disagreed with Java: " + fixture.label)
		print("PASS: %d shared Java/Godot camera fixtures." % fixtures.size())
	print("PASS: camera creation, multiple root/leaf cameras, transforms, flags, world blocks, and JSON round-trip.")
	quit(0)

func _number(value: float) -> Dictionary:
	return {"op": "number", "args": [value]}

func _fail(error: String) -> void:
	printerr(error)
	quit(1)
