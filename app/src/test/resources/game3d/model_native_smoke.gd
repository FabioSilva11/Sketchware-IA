extends SceneTree
const Host = preload("res://game3d/native_3d_host.tscn")

class MockAndroid extends Object:
	signal document_changed(document: String, selected: int, token: String, revision: int)
	signal viewport_command(action: String, value: String)
	var json := ""
	var mesh := PackedByteArray()
	var digest := ""
	var failed := false

	func viewport_ready() -> void:
		document_changed.emit(json, 4, "native-qa", 1)
	func scene_json() -> String: return json
	func model_bytes(id: String) -> PackedByteArray: return mesh if id == digest else PackedByteArray()
	func playtest_failed() -> void: failed = true

func _initialize() -> void:
	call_deferred("_test")

func _test() -> void:
	var scene: Dictionary = JSON.parse_string(FileAccess.get_file_as_string("res://fixture.json")).scenes[0].document
	var native := MockAndroid.new()
	native.json = JSON.stringify(scene)
	native.digest = scene.objects[3].asset_id
	native.mesh = FileAccess.get_file_as_bytes("res://PiramideQA.glb")

	Engine.register_singleton("Sketchware3DViewport", native)
	var editor := Host.instantiate()
	root.add_child(editor)
	await process_frame
	if not _rendered(editor.viewport._renderer):
		Engine.unregister_singleton("Sketchware3DViewport")
		native.free()
		quit(1)
		return
	editor.free()
	Engine.unregister_singleton("Sketchware3DViewport")

	Engine.register_singleton("Sketchware3DPlaytest", native)
	var preview := Host.instantiate()
	root.add_child(preview)
	await process_frame
	var ok := not native.failed and preview.viewport == null and preview.active_game != null and _rendered(preview.active_game.renderer)
	preview.free()
	Engine.unregister_singleton("Sketchware3DPlaytest")
	native.free()
	if ok:
		print("PASS: exact native editor and immersive runtime hosts both rendered the fixture.")
	quit(0 if ok else 1)

func _rendered(renderer: RefCounted) -> bool:
	var anchor: Node3D = renderer.get_node(4)
	if not is_instance_valid(anchor) or anchor.get_node_or_null("ImportedModel") == null:
		printerr(renderer.model_load_errors())
		return false
	return true
