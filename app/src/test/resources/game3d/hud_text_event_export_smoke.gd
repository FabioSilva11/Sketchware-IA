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
	var label := standalone.find_child("HudText1", true, false) as Label
	var other := standalone.find_child("HudText4", true, false) as Label
	if label == null or label.text != "Texto":
		return _fail("Exported scene did not preserve the authored HUD text")
	var button: Button
	for child in standalone.find_children("*", "Button", true, false):
		if (child as Button).text == "Botão":
			button = child
	if button == null or not button.is_visible_in_tree():
		return _fail("Exported game is missing the explicitly authored button")
	button.button_down.emit()
	await physics_frame
	await physics_frame
	if label.text != "Fase 2" or other == null or other.text != "Texto":
		return _fail("Exported runtime did not apply the authored button event")
	print("PASS: actual Java-produced project updates HUD at runtime.")
	quit(0)
func _fail(message: String) -> void:
	printerr(message)
	quit(1)
