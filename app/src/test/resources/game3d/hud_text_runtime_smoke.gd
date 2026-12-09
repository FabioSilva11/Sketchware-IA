extends SceneTree
const Graph = preload("res://game3d/scene_graph.gd")
const Play = preload("res://game3d/scene_playtest.gd")

func _initialize() -> void:
	call_deferred("_run")

func _run() -> void:
	var graph := Graph.new()
	var visible_id := graph.add_object("hud_text")
	var hidden_id := graph.add_object("hud_text")
	var off_id := graph.add_object("hud_text")
	if visible_id <= 0 or off_id <= hidden_id:
		return _fail("Setup: three independent screen labels")
	var setting := {"text":"Fase 1","color":"#33CCFF","x":100,"y":200,"width":400,"height":250}
	if not graph.update_object(visible_id, {"hud_text": setting}) or not graph.update_object(hidden_id, {"visible":false}) or not graph.update_object(off_id, {"active":false}):
		return _fail("Setup: set appearance, hide and deactivate")
	var viewport := SubViewport.new()
	viewport.size = Vector2i(600,400)
	root.add_child(viewport)
	var game := Play.new()
	if not game.configure(graph.snapshot()):
		return _fail("Screen labels should not block scene runtime")
	viewport.add_child(game)
	await process_frame
	await process_frame
	var label := game.find_child("HudText%d" % visible_id, true, false) as Label
	if label == null:
		return _fail("An active authored Texto HUD must render a real Label")
	if not (label.get_rect().position.is_equal_approx(Vector2(60,80)) and label.size.is_equal_approx(Vector2(240,100))):
		return _fail("Layout follows the first viewport's visible dimensions")
	if label.text != "Fase 1" or label.get_theme_color("font_color") != Color("#33CCFF"):
		return _fail("Runtime must actually render authored text and color")
	if game.find_child("HudText%d" % hidden_id, true, false) or game.find_child("HudText%d" % off_id, true, false):
		return _fail("Hidden and inactive HUD need no runtime widget")
	if game.renderer.get_node(visible_id) != null or game.solid_count != 0:
		return _fail("Screen labels must never enter the world render or collision")
	viewport.size = Vector2i(400,600)
	await process_frame
	await process_frame
	if not (label.position.is_equal_approx(Vector2(40,120)) and label.size.is_equal_approx(Vector2(160,150))):
		return _fail("Normalized anchors must survive orientation changes")
	print("PASS: real screen-space HUD, exact fields, resizes, inactive/hidden and no physics.")
	quit(0)

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
