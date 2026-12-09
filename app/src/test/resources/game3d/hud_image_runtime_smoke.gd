extends SceneTree
const Play := preload("res://game3d/scene_playtest.gd")
const Overlay := preload("res://game3d/scene_hud_overlay.gd")

func _initialize() -> void:
	call_deferred("_run")

func _run() -> void:
	var layer_image := Image.create_empty(6, 4, false, Image.FORMAT_RGBA8)
	layer_image.fill(Color(0.2, 0.5, 0.7, 0.6))
	var files := {
		"png": layer_image.save_png_to_buffer(),
		"jpg": layer_image.save_jpg_to_buffer(),
		"webp": layer_image.save_webp_to_buffer(true),
	}
	for format: String in files:
		var bytes: PackedByteArray = files[format]
		var hash := _digest(bytes)
		var decoded := Overlay.decode_image(bytes, hash, format, 24)
		if decoded == null or decoded.get_size() != Vector2i(6, 4):
			return _fail("Godot did not decode " + format)
		if Overlay.decode_image(bytes, hash, format, 23) != null:
			return _fail("A decoded image over budget must be rejected before decoding")
		if Overlay.decode_image(bytes, "0".repeat(64), format, 24) != null:
			return _fail("Hash mismatch")
	var state := {
		"version":4, "next_id":3, "goal":null, "scripts":{},
		"objects":[_widget(1, "hud_button"), _widget(2, "hud_image")],
	}
	state.objects[1].hud_image = {"asset_id":_digest(files.png), "format":"png", "x":0, "y":0, "width":1000, "height":1000}
	var rejected := Play.new()
	if rejected.configure(state):
		rejected.free()
		return _fail("A missing referenced image must prevent running, not show a fake image")
	rejected.free()
	var viewport := SubViewport.new()
	viewport.size = Vector2i(540, 720)
	root.add_child(viewport)
	var run := Play.new()
	if not run.configure(state, null, Callable(), func(id: String, format: String) -> PackedByteArray:
		return files[format] if id == _digest(files[format]) else PackedByteArray()):
		run.free()
		return _fail("The detached preview could not prepare the referenced image")
	viewport.add_child(run)
	await process_frame
	await process_frame
	var picture := run.find_child("HudImage2", true, false) as TextureRect
	var button := run.actor._jump_button as Button
	if picture == null or not picture.get_global_rect().has_point(button.get_global_rect().get_center()) 			or picture.mouse_filter != Control.MOUSE_FILTER_IGNORE:
		return _fail("A real full-screen image must cover, but not take input from, the button")
	if run.solid_count != 0 or run.renderer.get_node(2) != null:
		return _fail("Imagem HUD must not add a world object or physics")
	var touch := InputEventScreenTouch.new()
	touch.index = 5
	touch.position = button.get_global_rect().get_center()
	touch.pressed = true
	viewport.push_input(touch)
	if not run.actor.consume_authored_button():
		return _fail("Actual touch did not reach the button behind the image")
	print("PASS: Godot PNG/JPEG/WebP, hash and budget, missing preview asset, actual tap through image and no world collision.")
	quit()

func _widget(id: int, shape: String) -> Dictionary:
	return {"shape":shape, "name":shape, "id":id, "parent_id":0, "tags":[],
		"active":true, "visible":true, "locked":false, "position":[0,0,0], "rotation":[0,0,0], "scale":[1,1,1]}

func _digest(bytes: PackedByteArray) -> String:
	var context := HashingContext.new()
	context.start(HashingContext.HASH_SHA256)
	context.update(bytes)
	return context.finish().hex_encode()

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
