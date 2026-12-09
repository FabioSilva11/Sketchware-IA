extends SceneTree
const Graph = preload("res://game3d/scene_graph.gd")
const Play = preload("res://game3d/scene_playtest.gd")

func _initialize() -> void:
	call_deferred("_run")

func _run() -> void:
	var graph := Graph.new()
	var bar := graph.add_object("hud_bar")
	if bar <= 0:
		return _fail("Barra HUD is an explicit separate widget.")
	var spec := {"value":35,"color":"#22CC55","x":120,"y":250,"width":400,"height":60}
	if not graph.update_object(bar, {"hud_bar":spec}):
		return _fail("Barra HUD has an editable fill and percentage.")
	var wrong := spec.duplicate()
	wrong.value = 110
	if graph.update_object(bar, {"hud_bar":wrong}) or graph.get_object(bar).hud_bar != spec:
		return _fail("Out-of-range edits must leave the bar untouched.")
	var button := graph.add_object("hud_button")
	var label_id := graph.add_object("hud_text")
	var change := {"op":"set_hud_bar","args":[bar,{"op":"subtract","args":[
		{"op":"number","args":[80]},{"op":"number","args":[20]}]}]}
	var program := {"button_press":[change]}
	if graph.set_program({"start":[{"op":"set_hud_bar","args":[label_id,{"op":"number","args":[200]}]}]}):
		return _fail("The bar's numeric block must reject a text target.")
	if button <= 0 or not graph.set_program(program):
		return _fail("The typed manual bar statement must accept a numeric expression.")
	var loaded := Graph.new()
	if not loaded.from_json(graph.to_json()) or loaded.get_object(bar).hud_bar != spec:
		return _fail("Save round trip must keep the authored bar settings.")
	var port := SubViewport.new()
	port.size = Vector2i(600,400)
	root.add_child(port)
	var game := Play.new()
	if not game.configure(loaded.snapshot()):
		return _fail("The graph with a screen bar must be playable.")
	port.add_child(game)
	await process_frame
	await process_frame
	var control := game.find_child("HudBar%d" % bar, true, false) as ProgressBar
	if control == null or control.value != 35 or control.max_value != 100:
		return _fail("A real progress bar displays the authored fraction.")
	if not control.position.is_equal_approx(Vector2(72,100)) or not control.size.is_equal_approx(Vector2(240,24)):
		return _fail("The progress bar follows normalized viewport positions.")
	if game.renderer.get_node(bar) != null or game.solid_count != 0:
		return _fail("Screen UI never adds world nodes or collisions.")
	game.actor._jump_button.button_down.emit()
	await physics_frame
	await physics_frame
	if control.value != 60:
		return _fail("User-defined button event did not apply 80 - 20.")
	game.actor.restart()
	if control.value != 35 or loaded.get_object(bar).hud_bar != spec:
		return _fail("Restart should restore the authored value without rewriting it.")
	print("PASS: independent Barra HUD, saved layout, bounds, typed expression, restart and real progress renderer.")
	quit()

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
