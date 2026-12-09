extends SceneTree

const Graph = preload("res://game3d/scene_graph.gd")

func _initialize() -> void:
	var args := OS.get_cmdline_user_args()
	if args.size() != 1 or not FileAccess.file_exists(args[0]):
		return _fail("Supply shared fixtures from Game3DTriggerSchemaSmoke.")
	var fixtures: Variant = JSON.parse_string(FileAccess.get_file_as_string(args[0]))
	if not fixtures is Array or fixtures.size() < 15:
		return _fail("Missing shared fixtures.")
	for fixture: Dictionary in fixtures:
		if Graph.new().load_snapshot(fixture.scene) != fixture.expected:
			return _fail(fixture.label)
	var graph := Graph.new()
	var trigger := graph.add_object_at("trigger_box", Vector3(2, 1, -4))
	var placed := graph.get_object(trigger)
	if trigger == 0 or placed.name != "Gatilho" or not placed.active or not placed.visible or placed.scale != [1.0, 1.0, 1.0]:
		return _fail("Trigger defaults.")
	var witness := graph.add_object("cube")
	var before := graph.snapshot()
	if graph.duplicate_object(trigger) != 0 or graph.add_object("trigger_box") != 0 or graph.snapshot() != before:
		return _fail("Singleton rule must not partially mutate the state.")
	if not graph.set_transform(trigger, Vector3(4, 2, -3), Vector3(0, 45, 0), Vector3(2, 1, 3)):
		return _fail("Trigger pose must be editable.")
	var posed := graph.snapshot()
	if not graph.undo() or graph.snapshot() != before or not graph.redo() or graph.snapshot() != posed:
		return _fail("Trigger undo/redo failed.")
	var move := {"op": "move_xyz", "args": [witness,
		{"op": "number", "args": [1]}, {"op": "number", "args": [0]}, {"op": "number", "args": [0]}]}
	if not graph.set_program({"trigger_enter": [move], "trigger_exit": [move]}):
		return _fail("Trigger events must be independently editable.")
	var saved := graph.snapshot()
	var reopened := Graph.new()
	if not reopened.from_json(graph.to_json()) or reopened.snapshot() != saved:
		return _fail("Trigger scene and both events must reopen unchanged.")
	if not reopened.remove_object(trigger) or not reopened.snapshot().program.has("trigger_exit"):
		return _fail("Removing an unreferenced trigger must preserve event authoring for cleanup.")
	print("PASS Godot: %d shared trigger cases, defaults, transform, history and event reopen." % fixtures.size())
	quit(0)

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
