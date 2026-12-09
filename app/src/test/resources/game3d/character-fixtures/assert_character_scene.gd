extends SceneTree
## Exercises the scene validator, editor renderer, playtest and bundled runner.
const Graph = preload("res://game3d/scene_graph.gd")
const Collection = preload("res://game3d/scene_collection.gd")
const Playtest = preload("res://game3d/scene_playtest.gd")
const Renderer = preload("res://game3d/editor_scene_renderer.gd")
const Runner = preload("res://game3d/game_scene_runner.gd")
const CharacterLoader = preload("res://game3d/glb_character_loader.gd")

func _initialize() -> void:
	call_deferred("_run")

func _expect(condition: bool, detail: String) -> bool:
	if not condition:
		push_error(detail)
		quit(1)
	return condition

func _run() -> void:
	var args := OS.get_cmdline_user_args()
	if not _expect(args.size() == 1, "Expected fixture path"):
		return
	var bytes := FileAccess.get_file_as_bytes(args[0])
	var digest := CharacterLoader.new().content_id(bytes)
	var asset_source := func(id: String) -> PackedByteArray: return bytes if id == digest else PackedByteArray()
	var graph := Graph.new()
	var actor_id := graph.add_object("character")
	var floor_id := graph.add_object("cube")
	if not _expect(actor_id > 0 and floor_id > 0 and graph.set_transform(floor_id, Vector3(0, -0.55, 0), Vector3.ZERO, Vector3(8, 1, 8)), "Fixture scene setup"):
		return
	graph.set_transform(actor_id, Vector3(0, 1.5, 0), Vector3.ZERO, Vector3.ONE)
	var plain := graph.snapshot()
	var visual := {"asset_id": digest}
	if not _expect(graph.update_object(actor_id, {"character_visual": visual}), "Bind character_visual"):
		return
	if not _expect(not graph.update_object(floor_id, {"character_visual": visual}), "Non-actor took character visual"):
		return
	if not _expect(not graph.update_object(actor_id, {"character_visual": {"asset_id": digest, "clip": ""}}), "Invalid clip accepted"):
		return
	if not _expect((graph.get_object(actor_id).character_visual as Dictionary) == visual, "Bound values not canonical"):
		return
	var world := Node3D.new()
	root.add_child(world)
	var renderer := Renderer.new()
	renderer.set_character_model_source(asset_source)
	renderer.rebuild(world, graph.snapshot().objects)
	var anchor: Node3D = renderer.get_node(actor_id)
	var editor_visual := anchor.get_node_or_null("CharacterVisual") as Node3D
	if not _expect(editor_visual != null and not anchor.get_node("Shape").visible and renderer.select(actor_id),
			"Editor showed fallback or lost selection"):
		return
	var editor_player := editor_visual.find_children("*", "AnimationPlayer", true, false)[0] as AnimationPlayer
	if not _expect(not editor_player.is_playing(), "Editor unexpectedly animates"):
		return

	# Losing an asset in the editor still leaves the original selectable capsule.
	renderer.set_character_model_source(Callable())
	renderer.rebuild(world, graph.snapshot().objects)
	anchor = renderer.get_node(actor_id)
	if not _expect(anchor.get_node_or_null("CharacterVisual") == null and anchor.get_node("Shape").visible
			and renderer.select(actor_id) and not renderer.model_load_errors().is_empty(), "Editor fallback lost selection or diagnostic"):
		return

	var baseline := Playtest.new()
	if not _expect(baseline.configure(plain), "Baseline configure"):
		return
	root.add_child(baseline)
	var baseline_hull := (baseline.actor.player.get_node("Collision") as CollisionShape3D).shape as ConvexPolygonShape3D
	var points := baseline_hull.points
	baseline.free()

	var collection := Collection.new()
	var authored := graph.snapshot()
	authored.program = {"button_press": [{"op": "play_character_animation", "args": [actor_id, "Andar"]}]}
	if not _expect(graph.load_snapshot(authored) and collection.from_single("Arena", graph), "Collection setup"):
		return
	var runner := Runner.new()
	root.add_child(runner)
	if not _expect(runner.open_project(collection.snapshot(), Callable(), Callable(), asset_source), "Runner configure: " + runner.last_error):
		return
	var body := runner.runtime.actor.get_node("Player") as CharacterBody3D
	var hull := (body.get_node("Collision") as CollisionShape3D).shape as ConvexPolygonShape3D
	if not _expect(hull.points == points and runner.runtime._runtime_object(actor_id) == body, "Actor identity or collision hull changed"):
		return
	var model := body.get_node_or_null("CharacterVisual") as Node3D
	if not _expect(model != null and not body.get_node("Mesh").visible, "Runtime did not use cosmetic model"):
		return
	var player := model.find_children("*", "AnimationPlayer", true, false)[0] as AnimationPlayer
	var rig := model.find_children("*", "Skeleton3D", true, false)[0] as Skeleton3D
	var arm := rig.find_bone("Braco")
	if not _expect(not player.is_playing() and runner.runtime._run_scene_event("button_press")
			and player.current_animation == "Andar", "Runtime did not wait for explicit button block"):
		return
	player.seek(0.0, true)
	var early := rig.get_bone_pose_rotation(arm)
	player.seek(0.5, true)
	if not _expect(early.angle_to(rig.get_bone_pose_rotation(arm)) > 1.0, "Character pose does not change"):
		return
	body.position.x = 1.2
	if not _expect(model.global_position.x == body.global_position.x, "Cosmetic model did not follow the actor"):
		return
	for _step in range(60):
		await physics_frame
	if not _expect(body.is_on_floor() and absf(body.position.y - 0.40) < 0.12, "Actor stopped colliding with the authored floor"):
		return
	if not _expect(not runner.open_project(collection.snapshot()) and runner.runtime.actor.player == body,
			"Missing visual failed to preserve running scene"):
		return
	var unknown_clip := collection.snapshot()
	unknown_clip.scenes[0].document.program.button_press[0].args[1] = "NaoExiste"
	var bad = Runner.new()
	root.add_child(bad)
	if not _expect(bad.open_project(unknown_clip, Callable(), Callable(), asset_source)
			and not bad.runtime._run_scene_event("button_press"), "Unknown clip must not play"):
		return
	bad.free()
	if not _expect(runner.restart_current() and runner.runtime.actor.player.get_node_or_null("CharacterVisual") != null,
			"Restart lost visual asset source"):
		return

	var bundled_path := "res://game3d-character-models/" + digest + ".glb"
	var dst := FileAccess.open(bundled_path, FileAccess.WRITE)
	if not _expect(dst != null, "Test project missing character bundle directory"):
		return
	dst.store_buffer(bytes)
	dst.close()
	if not _expect(collection.save("res://character-scene.json") and runner.open_bundle("res://character-scene.json"),
			"Bundled runner did not load staged character file: " + runner.last_error):
		return
	if not _expect(runner.runtime.actor.player.get_node_or_null("CharacterVisual") != null, "Bundle lost visual"):
		return
	if not _expect(graph.update_object(actor_id, {"character_visual": null}) and not graph.get_object(actor_id).has("character_visual"),
			"Removal did not restore default authoring shape"):
		return
	runner.free()
	world.free()
	print("PASS: detached editor pose, explicit runtime clip, same actor/hull, floor collision, restart and bundle")
	quit(0)
