extends SceneTree

func _initialize() -> void:
	call_deferred("_run")

func _run() -> void:
	var main := load(ProjectSettings.get_setting("application/run/main_scene")) as PackedScene
	if main == null:
		return _fail("No game entry point in Java export.")
	var host := main.instantiate()
	root.add_child(host)
	await process_frame
	await process_frame
	var picture := host.find_child("HudImage1", true, false) as TextureRect
	if picture == null or picture.texture == null:
		return _fail("The export entry point needs to draw the imported image.")
	if picture.mouse_filter != Control.MOUSE_FILTER_IGNORE:
		return _fail("Decorative picture must not consume input.")
	var actual := picture.texture.get_image()
	if actual.get_size() != Vector2i(5,3) or not actual.get_pixel(0,0).is_equal_approx(Color("#66CC3388")):
		return _fail("The actual Godot texture must contain the exported PNG's pixels.")
	if not is_equal_approx(picture.anchor_left, 0.125) or not is_equal_approx(picture.anchor_top, 0.25):
		return _fail("Screen-relative placement must survive ZIP export.")
	print("PASS: Java ZIP entry point renders the expected actual transparent picture without intercepting input.")
	quit()

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
