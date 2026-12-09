extends SceneTree
const Graph = preload("res://game3d/scene_graph.gd")
const Play = preload("res://game3d/scene_playtest.gd")
const Program = preload("res://game3d/scene_block_program.gd")

func _initialize() -> void:
	call_deferred("_run")

func _run() -> void:
	var graph := Graph.new()
	var id := graph.add_object("hud_text")
	var second := graph.add_object("hud_text")
	var cube := graph.add_object("cube")
	graph.add_object("hud_button")
	var authored := graph.get_object(id).hud_text.text as String
	var set_text := {"op":"set_hud_text","args":[id,"Fase 2"]}
	if graph.set_program({"start":[{"op":"set_hud_text","args":[cube,"X"]}]}):
		return _fail("World object must not be a valid HUD target")
	if graph.set_program({"start":[{"op":"set_hud_text","args":[id,"quebra\nlinha"]}]}):
		return _fail("HUD literal must reject line breaks")
	if not graph.set_program({"button_press":[set_text]}):
		return _fail("Valid explicit Texto HUD statement must be accepted")
	var snapshot := graph.snapshot()
	var game := Play.new()
	if not game.configure(snapshot):
		return _fail("Configured scene must accept typed HUD statement")
	root.add_child(game)
	var label := game.find_child("HudText%d" % id, true, false) as Label
	var other := game.find_child("HudText%d" % second, true, false) as Label
	if label == null or label.text != authored:
		return _fail("Without input the authored text stays unchanged")
	game.actor._jump_button.button_down.emit()
	await physics_frame
	await physics_frame
	if label.text != "Fase 2" or other.text != authored:
		return _fail("Touch updates only the explicitly chosen HUD label")
	game.actor.restart()
	if label.text != authored or graph.snapshot() != snapshot:
		return _fail("Restart restores text without changing the scene document")
	game.free()

	var algorithm := Program.new()
	var failed := {"start":[set_text,{"op":"set_var","args":["x",{"op":"divide","args":[
		{"op":"number","args":[1]},{"op":"number","args":[0]}]}]}]}
	if not algorithm.call("configure", failed, func(_id: int) -> Node3D: return null, 0, Callable(), {id: "hud_text"}):
		return _fail("A screen ID does not require a Node3D")
	if algorithm.run_event("start") or not algorithm.hud_text_updates().is_empty():
		return _fail("A failed event must discard its staged HUD edits")
	print("PASS: manual HUD event, operand validation, targeted update, restart and rollback.")
	quit(0)

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
