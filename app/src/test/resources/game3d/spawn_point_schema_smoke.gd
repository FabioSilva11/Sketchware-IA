extends SceneTree

const Graph = preload("res://game3d/scene_graph.gd")

func _initialize() -> void:
	var args := OS.get_cmdline_user_args()
	if args.size() != 1 or not FileAccess.file_exists(args[0]):
		return _fail("Supply fixtures from Game3DSpawnPointSchemaSmoke.")
	var fixtures: Variant = JSON.parse_string(FileAccess.get_file_as_string(args[0]))
	if not fixtures is Array or fixtures.size() < 23:
		return _fail("Missing shared fixtures.")
	for fixture: Dictionary in fixtures:
		if Graph.new().load_snapshot(fixture.scene) != fixture.expected:
			return _fail(fixture.label)
	var graph := Graph.new()
	var character := graph.add_object("character")
	var cube := graph.add_object("cube")
	var marker := graph.add_object_at("spawn_point", Vector3(2, 1, -4))
	if marker == 0 or graph.get_object(marker).name != "Ponto de início" or graph.get_object(marker).position != [2.0, 1.0, -4.0]:
		return _fail("Marker placement must retain authored position and name.")
	var before := graph.snapshot()
	if graph.get_object(character).has("spawn_point_id") or graph.update_object(character, {"spawn_point_id": cube}) or graph.update_object(cube, {"spawn_point_id": marker}) or graph.snapshot() != before:
		return _fail("No automatic link, wrong target or non-character source.")
	if not graph.update_object(character, {"spawn_point_id": marker}):
		return _fail("Explicit same-scene spawn target must be accepted.")
	var linked := graph.snapshot()
	if graph.remove_object(marker) or graph.duplicate_object(marker) != 0 or graph.snapshot() != linked:
		return _fail("No dangling link or second marker, with no partial edit.")
	if not graph.undo() or graph.snapshot() != before or not graph.redo() or graph.snapshot() != linked:
		return _fail("Undo/redo must preserve the explicit reference.")
	if not graph.update_object(marker, {"active": false, "visible": false}) or graph.get_object(character).get("spawn_point_id") != marker:
		return _fail("Disabling or hiding a marker must not erase the link.")
	var reopened := Graph.new()
	if not reopened.from_json(graph.to_json()) or reopened.snapshot() != graph.snapshot():
		return _fail("Link and marker settings must survive save/reopen.")
	if not reopened.update_object(character, {"spawn_point_id": null}) or reopened.get_object(character).has("spawn_point_id") or not reopened.remove_object(marker):
		return _fail("User unlink should allow marker deletion.")
	print("PASS Godot: %d shared spawn cases and explicit link, copy, deletion, history, reopen." % fixtures.size())
	quit(0)

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
