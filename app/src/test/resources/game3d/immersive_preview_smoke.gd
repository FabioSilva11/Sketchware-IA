extends SceneTree

const Graph = preload("res://game3d/scene_graph.gd")
const Collection = preload("res://game3d/scene_collection.gd")
const Host = preload("res://game3d/native_3d_host.tscn")
const BRIDGE := "Sketchware3DPlaytest"

class FakeBridge extends Object:
	var source := ""
	var collection_source := ""
	var selected_id := 0
	var failed := false
	func scene_json() -> String: return source
	func collection_json() -> String: return collection_source
	func preview_scene_id() -> int: return selected_id
	func playtest_failed() -> void: failed = true

func _initialize() -> void:
	call_deferred("_test")

func _test() -> void:
	var model := Graph.new()
	var id := model.add_object_at("cube", Vector3(1, 0, 5))
	var authored := model.snapshot()
	authored.program = {"start":[{"op":"set_xyz","args":[id,
		{"op":"number","args":[3]},{"op":"number","args":[0]},{"op":"number","args":[5]}]}], "update":[]}
	var native := FakeBridge.new()
	native.source = JSON.stringify(authored)
	Engine.register_singleton(BRIDGE, native)
	var host := Host.instantiate()
	root.add_child(host)
	await process_frame
	if native.failed or host.viewport != null or host.active_game == null:
		_fail(native, "Preview must create only a playable scene")
		return
	var cube: Node3D = host.active_game.renderer.get_node(id)
	if cube == null or not is_equal_approx(cube.position.x, 3.0) or authored.objects[0].position[0] != 1:
		_fail(native, "Entry event must move the runtime object but not the editor source")
		return
	host.free()
	var collection := Collection.new()
	var selected := Graph.new()
	selected.add_object("hud_button")
	if not collection.from_single("Original", model) or collection.create("Seleção") != 2 			or not selected.set_program({"button_press":[{"op":"switch_scene","args":[1]}]}) 			or not collection.replace_scene(2, selected.snapshot()):
		return _fail(native, "Could not build two-scene preview fixture.")
	native.collection_source = JSON.stringify(collection.snapshot())
	native.selected_id = 2
	host = Host.instantiate()
	root.add_child(host)
	if host.active_game == null or host.active_game._button_id <= 0:
		return _fail(native, "Native preview must start in the editor-selected scene.")
	host.active_game.actor._jump_button.button_down.emit()
	for frame in range(4):
		await physics_frame
	if host.active_game == null or host.active_game._button_id != 0 or host.active_game.renderer.get_node(id) == null:
		return _fail(native, "Native preview did not use the shared runner to switch scenes.")
	host.free()
	native.collection_source = ""
	native.source = "not json"
	host = Host.instantiate()
	root.add_child(host)
	if not native.failed or host.viewport != null or host.active_game != null:
		_fail(native, "Bad snapshots must report failure without creating editor or game")
		return
	host.free()
	Engine.unregister_singleton(BRIDGE)
	native.free()
	print("PASS: dedicated Godot playtest, start blocks, unchanged source, selected collection scene, switch, and invalid snapshot.")
	quit(0)

func _fail(native: Object, message: String) -> void:
	Engine.unregister_singleton(BRIDGE)
	native.free()
	push_error(message)
	quit(1)
