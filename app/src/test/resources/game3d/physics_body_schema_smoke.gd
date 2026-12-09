extends SceneTree

const Graph = preload("res://game3d/scene_graph.gd")

func _initialize() -> void:
	var args := OS.get_cmdline_user_args()
	if args.size() != 1 or not FileAccess.file_exists(args[0]):
		return _fail("Supply fixtures from Game3DPhysicsBodySchemaSmoke.")
	var fixtures: Variant = JSON.parse_string(FileAccess.get_file_as_string(args[0]))
	if not fixtures is Array or fixtures.size() < 24:
		return _fail("Missing shared fixtures.")
	for fixture: Dictionary in fixtures:
		if Graph.new().load_snapshot(fixture.scene) != fixture.expected:
			return _fail(fixture.label)
	var graph := Graph.new()
	var body := graph.add_object_at("physics_box", Vector3(2, 1, -4))
	var placed := graph.get_object(body)
	if body == 0 or placed.name != "Corpo físico (caixa)" or placed.position != [2.0, 4.0, -4.0] or placed.rigid_body != {"mass": 1.0, "gravity": true} or not placed.active or not placed.visible:
		return _fail("Body defaults or placement height incorrect.")
	var before := graph.snapshot()
	for invalid: float in [INF, -INF, NAN]:
		if graph.update_object(body, {"rigid_body": {"mass": invalid, "gravity": true}}) or graph.snapshot() != before:
			return _fail("Nonfinite settings must not mutate body.")
	if not graph.update_object(body, {"rigid_body": {"mass": 4.0, "gravity": false}}):
		return _fail("Valid body settings not editable.")
	var saved := graph.snapshot()
	if not graph.undo() or graph.snapshot() != before or not graph.redo() or graph.snapshot() != saved:
		return _fail("Body settings undo and redo must round-trip.")
	var reopened := Graph.new()
	if not reopened.from_json(graph.to_json()) or reopened.snapshot() != saved:
		return _fail("Body pose/settings must survive JSON save/reopen.")
	for i in range(7):
		if graph.duplicate_object(body) == 0:
			return _fail("Body limit too low, or copied payload lost.")
	var full := graph.snapshot()
	if graph.duplicate_object(body) != 0 or graph.add_object("physics_box") != 0 or graph.snapshot() != full:
		return _fail("Enforce body cap in duplicate/add without mutation.")
	print("PASS Godot: %d shared physics box cases, defaults, finite settings, history and reopen." % fixtures.size())
	quit(0)

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
