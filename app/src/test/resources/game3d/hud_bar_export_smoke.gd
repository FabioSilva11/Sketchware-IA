extends SceneTree
func _initialize() -> void:
	call_deferred("_run")
func _run() -> void:
	var main := load(ProjectSettings.get_setting("application/run/main_scene")) as PackedScene
	if main == null:
		return _fail("Cannot load the ZIP entry point")
	var standalone := main.instantiate()
	root.add_child(standalone)
	await process_frame
	var bar := standalone.find_child("HudBar1", true, false) as ProgressBar
	if bar == null or bar.value != 35:
		return _fail("Initial progress must match the exported Java document")
	var button: Button
	var reset: Button
	for child in standalone.find_children("*", "Button", true, false):
		if (child as Button).text == "Botão":
			button = child
		elif (child as Button).text == "Reiniciar":
			reset = child
	if button == null or reset == null:
		return _fail("Missing authored button or preview reset")
	button.button_down.emit()
	await physics_frame
	await physics_frame
	if bar.value != 30:
		return _fail("Exported runtime did not apply the authored event")
	reset.pressed.emit()
	if bar.value != 35:
		return _fail("Reset did not restore the authored progress")
	print("PASS: Java-produced export renders, updates and resets Barra HUD.")
	quit(0)
func _fail(message: String) -> void:
	printerr(message)
	quit(1)
