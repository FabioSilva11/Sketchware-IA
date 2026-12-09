extends SceneTree

const Graph = preload("res://game3d/scene_graph.gd")
const Collection = preload("res://game3d/scene_collection.gd")
const Runner = preload("res://game3d/game_scene_runner.gd")
const BlockProgram = preload("res://game3d/scene_block_program.gd")

const WIDE := Vector3(1, 6, 10)
const CLOSE := Vector3(5, 2, 3)
const FALLBACK := Vector3(0, 4.4, 7.3)

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var graph := Graph.new()
	var wide := graph.add_object("camera", "Câmera aberta")
	var close := graph.add_object("camera", "Câmera próxima")
	var target := graph.add_object("group", "Alvo")
	if wide != 1 or close != 2 or target != 3:
		return _fail("Não foi possível adicionar duas câmeras nomeadas.")
	if not graph.set_transform(wide, WIDE, Vector3.ZERO, Vector3.ONE) or not graph.set_transform(close, CLOSE, Vector3(15, 30, 10), Vector3.ONE):
		return _fail("Transformação da câmera recusada.")
	if not graph.update_object(wide, {"active": true, "camera_preview": true}) or not graph.update_object(close, {"active": true, "camera_preview": false}):
		return _fail("Configuração de prévia recusada.")
	var original := graph.snapshot()
	var invalid := original.duplicate(true)
	invalid.objects[1].camera_preview = true
	if Graph.new().load_snapshot(invalid) or graph.reparent(wide, target) or graph.reparent(target, wide):
		return _fail("Prévia duplicada ou hierarquia de câmera aceita.")
	if graph.set_program({"start": [{"op":"set_active_camera","args":[target]}]}) or graph.set_program({"start": [{"op":"set_camera_target","args":[wide,wide]}]}) or graph.set_program({"start": [{"op":"set_camera_target","args":[wide,close]}]}):
		return _fail("Tipo inválido de câmera ou alvo foi aceito.")
	var program := {
		"trigger_enter": [
			{"op":"set_active_camera","args":[close]},
			{"op":"set_camera_target","args":[close,target]},
		],
		"trigger_exit": [{"op":"clear_camera_target","args":[close]}],
	}
	if not graph.from_json(JSON.stringify(original)) or not graph.set_program(program):
		return _fail("O programa de câmera não foi reconhecido.")
	var collection := Collection.new()
	if not collection.from_single("Câmeras", graph):
		return _fail("Não criou coleção.")
	var empty := collection.create("Sem câmera selecionada")
	var unselected := original.duplicate(true)
	unselected.objects[0].camera_preview = false
	if not collection.replace_scene(empty, unselected):
		return _fail("Não criou cena de fallback.")
	var runner := Runner.new()
	root.add_child(runner)
	if not runner.open_project(collection.snapshot()) or not _pose(WIDE):
		return _fail("A câmera inicial marcada não venceu.")
	var runtime = runner.runtime
	var anchor: Node3D = runtime.renderer.get_node(target)
	if not runtime._run_scene_event("trigger_enter"):
		return _fail("Blocos de câmera falharam.")
	await physics_frame
	await physics_frame
	if not _pose(CLOSE):
		return _fail("Troca de câmera alterou a pose inicial.")
	anchor.position += Vector3(2, 1, 3)
	await physics_frame
	await physics_frame
	if not _pose(CLOSE + Vector3(2, 1, 3)) or not root.get_camera_3d().global_basis.is_equal_approx(Basis.from_euler(Vector3(15, 30, 10) * PI / 180.0)):
		return _fail("Seguimento não preservou deslocamento e orientação.")
	if not runtime._run_scene_event("trigger_enter"):
		return _fail("Repetir ligação falhou.")
	anchor.position += Vector3.RIGHT
	await physics_frame
	await physics_frame
	if not _pose(CLOSE + Vector3(3, 1, 3)):
		return _fail("Repetir ligação perdeu o deslocamento.")
	if not runtime._run_scene_event("trigger_exit"):
		return _fail("Bloco de limpar câmera falhou.")
	await physics_frame
	await physics_frame
	if not _pose(CLOSE):
		return _fail("Limpar ligação não restaurou a pose base.")
	if not runtime._run_scene_event("trigger_enter"):
		return _fail("Não religou a câmera.")
	anchor.queue_free()
	await process_frame
	await physics_frame
	await physics_frame
	if not _pose(CLOSE):
		return _fail("Remover alvo não limpou a ligação inválida.")
	if not runner.restart_current() or not _pose(WIDE):
		return _fail("Reinício reteve o estado da câmera.")
	if not runner.runtime._run_scene_event("trigger_enter") or not runner.switch_scene(empty) or not _pose(FALLBACK):
		return _fail("Outra cena não restaurou o fallback original.")
	if not runner.switch_scene(1) or not _pose(WIDE):
		return _fail("Reabrir cena reteve a escolha do jogador.")
	var legacy_explicit := original.duplicate(true)
	legacy_explicit.objects[1].erase("camera_preview")
	legacy_explicit.objects[1].active = false
	legacy_explicit.program = {"start": [{"op":"set_active_camera","args":[close]}]}
	var legacy_scene := collection.create("Câmera antiga acionada por bloco")
	if not collection.replace_scene(legacy_scene, legacy_explicit) or not runner.open_project(collection.snapshot()) or not runner.switch_scene(legacy_scene) or not _pose(CLOSE):
		return _fail("Câmera antiga, visível mas não selecionada, não pôde ser ativada pelo bloco.")
	var disabled := original.duplicate(true)
	disabled.objects[1].active = false
	disabled.program = legacy_explicit.program
	if not collection.replace_scene(legacy_scene, disabled) or not runner.open_project(collection.snapshot()) or not runner.switch_scene(legacy_scene) or not _pose(WIDE):
		return _fail("Ativação por bloco ignorou câmera explicitamente desativada.")
	var hidden := original.duplicate(true)
	hidden.objects[2].visible = false
	hidden.program = {"start": program.trigger_enter}
	if not collection.replace_scene(legacy_scene, hidden) or not runner.open_project(collection.snapshot()) or not runner.switch_scene(legacy_scene) or not _pose(CLOSE):
		return _fail("Seleção explícita no evento Ao iniciar não funcionou.")
	var hidden_target: Node3D = runner.runtime.renderer.get_node(target)
	hidden_target.position += Vector3(2, 1, 3)
	await physics_frame
	await physics_frame
	if not _pose(CLOSE):
		return _fail("Câmera seguiu alvo oculto.")
	var grouped := Graph.new()
	var grouped_camera := grouped.add_object("camera", "Frente")
	var parent_id := grouped.add_object("group", "Grupo")
	var child_id := grouped.add_object("group", "Alvo filho", parent_id)
	if not grouped.set_transform(grouped_camera, CLOSE, Vector3.ZERO, Vector3.ONE) or not grouped.set_transform(parent_id, Vector3.ZERO, Vector3(0, 90, 0), Vector3(2, 2, 2)):
		return _fail("Não preparou hierarquia para seguimento.")
	if not grouped.set_program({"start": [
		{"op":"set_active_camera","args":[grouped_camera]},
		{"op":"move_xyz","args":[parent_id,_number(0),_number(3),_number(0)]},
		{"op":"set_camera_target","args":[grouped_camera,child_id]},
		{"op":"move_xyz","args":[child_id,_number(1),_number(0),_number(0)]},
		{"op":"move_xyz","args":[parent_id,_number(0),_number(2),_number(0)]},
	]}):
		return _fail("Não salvou blocos com alvo filho.")
	if not collection.replace_scene(legacy_scene, grouped.snapshot()) or not runner.open_project(collection.snapshot()) or not runner.switch_scene(legacy_scene) or not _pose(CLOSE + Vector3(0, 2, -2)):
		return _fail("Seguimento ignorou a ordem dos blocos ou a transformação do pai.")
	if not _assert_transaction():
		return _fail("Um evento abortado deixou sair ações de câmera.")
	print("PASS: multiple authored cameras, preview fallback, selection, positional following, clear, lifecycle, transactional actions.")
	quit(0)

func _assert_transaction() -> bool:
	var node := Node3D.new()
	var program := BlockProgram.new()
	var blocks := {"start": [{"op":"set_active_camera","args":[1]}, {"op":"clear_camera_target","args":[1]}]}
	var result: bool = program.configure(blocks, func(_id: int) -> Node3D: return node) and not program.run_event("start", 1) and program.camera_actions().is_empty()
	node.free()
	return result

func _number(value: float) -> Dictionary:
	return {"op":"number","args":[value]}

func _pose(position: Vector3) -> bool:
	var camera := root.get_camera_3d()
	return is_instance_valid(camera) and camera.global_position.is_equal_approx(position)

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
