extends SceneTree

const Graph = preload("res://game3d/scene_graph.gd")

func _initialize() -> void:
	var args := OS.get_cmdline_user_args()
	if args.size() != 1 or not FileAccess.file_exists(args[0]):
		return _fail("Supply shared fixtures from Game3DColliderBoxSchemaSmoke.")
	var fixtures: Variant = JSON.parse_string(FileAccess.get_file_as_string(args[0]))
	if not fixtures is Array or fixtures.size() < 17:
		return _fail("Missing shared fixtures.")
	for fixture: Dictionary in fixtures:
		if Graph.new().load_snapshot(fixture.scene) != fixture.expected:
			return _fail(fixture.label)
	var graph := Graph.new()
	var box := graph.add_object_at("collider_box", Vector3(2, 1, -4))
	var authored := graph.get_object(box)
	if box == 0 or authored.name != "Colisor de caixa" or not authored.active or not authored.visible or authored.position != [2.0, 1.0, -4.0] or authored.scale != [1.0, 1.0, 1.0]:
		return _fail("Box placement defaults.")
	var before := graph.snapshot()
	if not graph.set_transform(box, Vector3(4, 2, -3), Vector3(0, 45, 0), Vector3(2, 1, 3)):
		return _fail("Box pose must be editable.")
	var after := graph.snapshot()
	if not graph.undo() or graph.snapshot() != before or not graph.redo() or graph.snapshot() != after:
		return _fail("Box undo/redo failed.")
	var reopened := Graph.new()
	if not reopened.from_json(graph.to_json()) or reopened.snapshot() != after:
		return _fail("Box save/reopen failed.")
	for i in range(23):
		if graph.add_object("collider_box") == 0:
			return _fail("Box limit too low.")
	before = graph.snapshot()
	if graph.add_object("collider_box") != 0 or graph.duplicate_object(box) != 0 or graph.snapshot() != before:
		return _fail("Box limit must hold during creation and duplicate must be atomic.")
	print("PASS Godot: %d shared collider-box cases, defaults, transform, undo/redo, JSON reopen." % fixtures.size())
	quit(0)

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
