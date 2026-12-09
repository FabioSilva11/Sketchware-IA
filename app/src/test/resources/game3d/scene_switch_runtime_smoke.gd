extends SceneTree

const Graph = preload("res://game3d/scene_graph.gd")
const Collection = preload("res://game3d/scene_collection.gd")
const Runner = preload("res://game3d/game_scene_runner.gd")
const SWITCH_TO_A := {"op":"switch_scene","args":[1]}
const SWITCH_TO_B := {"op":"switch_scene","args":[2]}

func _initialize() -> void:
	_verify.call_deferred()

func _verify() -> void:
	var a := _playable(2.0, false)
	var b := _playable(0.0, true)
	var collection := Collection.new()
	if not collection.from_single("A", a) or collection.create("B") != 2:
		return _fail("Cannot build 2-scene fixture.")
	if a.set_program({"start": [SWITCH_TO_B]}) or a.set_program({"update": [SWITCH_TO_B]}):
		return _fail("Autonomous scene switches should not be accepted in start/update.")
	if not a.set_program({"trigger_enter": [
		{"op":"if","args":[{"op":"boolean","args":[true]}],"body":[SWITCH_TO_B]},
	]}) or not b.set_program({"trigger_enter":[SWITCH_TO_A], "button_press":[SWITCH_TO_A]}):
		return _fail("Switch Scene block was rejected in native trigger or HUD event.")
	if not collection.replace_scene(1, a.snapshot()) or not collection.replace_scene(2, b.snapshot()):
		return _fail("Valid cross-scene references were rejected.")
	if collection.delete_scene(2):
		return _fail("A referenced scene may not be deleted.")
	for invalid: Array in [[1, 1], [1, 99]]:
		var malformed := collection.snapshot()
		malformed.scenes[0].document.program = {"trigger_enter":[{"op":"switch_scene","args":[invalid[1]]}]}
		if Collection.new().load_snapshot(malformed):
			return _fail("A self or missing scene destination was accepted.")
	var runner := Runner.new()
	root.add_child(runner)
	if not runner.open_project(collection.snapshot()) or runner.current_scene_id != 1:
		return _fail("Runtime did not start at saved initial.")
	var original: Node3D = runner.runtime
	var player: CharacterBody3D = original.actor.player
	for frame in range(16):
		await physics_frame
	player.velocity.x = 5.0
	for frame in range(70):
		await physics_frame
		if runner.current_scene_id == 2:
			break
	if runner.current_scene_id != 2 or not is_instance_valid(runner.runtime.actor.player):
		return _fail("Character crossed Area3D without author-triggered scene transition.")
	# Actual overlapping spawn enters the new trigger, but it must not immediately
	# send the player back to the previous scene automatically.
	for frame in range(20):
		await physics_frame
	if runner.current_scene_id != 2:
		return _fail("New scene's overlapping spawn auto-chained back.")
	if not runner.restart_current() or runner.current_scene_id != 2:
		return _fail("Restart current did not reset scene B.")
	await process_frame
	var position: Vector2 = runner.runtime.actor._jump_button.get_global_rect().get_center()
	for pressed in [true, false]:
		var touch := InputEventScreenTouch.new()
		touch.index = 2
		touch.position = position
		touch.pressed = pressed
		root.push_input(touch, true)
	for frame in range(4):
		await physics_frame
	if runner.current_scene_id != 1:
		return _fail("Actual HUD touch did not switch scenes during trigger settle.")
	for frame in range(10):
		await physics_frame
	var doomed: Node3D = runner.runtime
	if not doomed._run_scene_event("trigger_enter") or not runner._switch_pending:
		return _fail("Could not stage on-screen restart case.")
	doomed.actor.restart()
	await process_frame
	if runner.runtime != doomed or runner._switch_pending:
		return _fail("On-screen restart retained a pending transition.")
	for frame in range(10):
		await physics_frame
	if not doomed._run_scene_event("trigger_enter") or not runner._switch_pending or not runner.restart_current():
		return _fail("Could not stage stale-runtime case.")
	await process_frame
	if runner.current_scene_id != 1 or runner.runtime == doomed:
		return _fail("Stale request survived replacement of its issuing runtime.")
	# A transaction that requests a destination then fails must not signal it.
	var bad: Dictionary = a.snapshot()
	bad.program = {"trigger_enter":[SWITCH_TO_B,{"op":"move_xyz","args":[1,
		{"op":"divide","args":[_n(1),_n(0)]},_n(0),_n(0)]}]}
	if not collection.replace_scene(1, bad) or not runner.open_project(collection.snapshot()):
		return _fail("Could not stage rollback case.")
	for frame in range(10):
		await physics_frame
	if runner.runtime._run_scene_event("trigger_enter") or runner._switch_pending:
		return _fail("Expected division by zero to fail transaction without queuing a switch.")
	await process_frame
	if runner.current_scene_id != 1:
		return _fail("Failed event leaked its staged scene switch.")
	print("PASS: validated cross-scene destinations; real trigger and HUD transition; settle, stale request, restart and transactional rollback.")
	quit(0)

func _playable(trigger_x: float, hud: bool) -> RefCounted:
	var graph := Graph.new()
	graph.add_object("character")
	var floor_id := graph.add_object_at("plane", Vector3(0,-0.025,0))
	graph.set_transform(floor_id, Vector3(0,-0.025,0), Vector3.ZERO, Vector3(16,1,16))
	var trigger := graph.add_object("trigger_box")
	graph.set_transform(trigger, Vector3(trigger_x,1,0), Vector3.ZERO, Vector3(1,3,2))
	if hud:
		graph.add_object("hud_button")
	return graph

func _n(value: float) -> Dictionary:
	return {"op":"number","args":[value]}

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
