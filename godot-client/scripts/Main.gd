extends Node3D

const COLOR_HIT := Color(0.2, 0.9, 0.3, 0.85)
const COLOR_TESTED := Color(1.0, 0.65, 0.1, 0.6)
const COLOR_SKIPPED := Color(0.6, 0.6, 0.6, 0.25)
const COLOR_DEFAULT := Color(0.4, 0.6, 1.0, 0.45)
const COLOR_OBSTACLE := Color(1.0, 0.3, 0.0, 0.95)
const COLOR_ROBOT := Color(0.2, 0.8, 1.0)
const COLOR_GOAL := Color(1.0, 0.2, 0.8)
const COLOR_TRAIL := Color(0.3, 0.9, 1.0)

var _world: Node3D      # holds boxes and ray; cleared on every redraw
var _hud: VisualizerHUD
var _cam3d: OrbitCamera # orbit camera that already exists in the scene
var _cam2d: Camera3D    # top-down orthographic camera, created in code
var _scenario := ""
var _trail := {}        # step (int) -> Vector3, reset when the scenario changes

func _ready():
	_cam3d = $Camera3D
	_cam2d = Camera3D.new()
	_cam2d.projection = Camera3D.PROJECTION_ORTHOGONAL
	_cam2d.rotation_degrees = Vector3(-90, 0, 0)   # look straight down
	add_child(_cam2d)
	_world = Node3D.new()
	_world.name = "World"
	add_child(_world)
	_hud = VisualizerHUD.new()
	add_child(_hud)
	var demo := DemoController.new()
	demo.step_changed.connect(show_step)
	add_child(demo)
	demo.start()

func _unhandled_input(event):
	if event is InputEventKey and event.pressed and not event.echo:
		if event.keycode == KEY_T:
			_set_view_2d(true)
		elif event.keycode == KEY_ESCAPE:
			_set_view_2d(false)

func _set_view_2d(enable: bool):
	if enable:
		_cam2d.make_current()
	else:
		_cam3d.make_current()
	# stop the orbit camera from rotating while the 2D view is active
	_cam3d.set_process_unhandled_input(not enable)

func show_step(data: Dictionary):
	for child in _world.get_children():
		_world.remove_child(child)
		child.queue_free()
	var scene: Dictionary = data["scene"]
	var result: Dictionary = data["result"]
	var scenario := str(data.get("scenario", scene.get("scene_id", "")))
	var step := int(data.get("step", 1))
	var new_scenario := scenario != _scenario
	if new_scenario:
		_scenario = scenario
		_trail.clear()
	var is_lidar: bool = scene.has("lidar") and result.has("rays")

	var tested: Array = result["tested_box_ids"]
	var skipped: Array = result["skipped_box_ids"]
	var bounds_min := Vector3(INF, INF, INF)
	var bounds_max := Vector3(-INF, -INF, -INF)
	for b in scene["boxes"]:
		var id := str(b["id"])
		var bmin := DataLoader.to_vec3(b["min"])
		var bmax := DataLoader.to_vec3(b["max"])
		var color := COLOR_DEFAULT
		if id.begins_with("obstacle"):
			color = COLOR_OBSTACLE
		elif id == str(result["hit_id"]):
			color = COLOR_HIT
		elif id in tested:
			color = COLOR_TESTED
		elif id in skipped:
			color = COLOR_SKIPPED
		_add_box(id, bmin, bmax, color)
		bounds_min = bounds_min.min(bmin)
		bounds_max = bounds_max.max(bmax)

	var ray: Dictionary = scene["ray"]
	var origin := DataLoader.to_vec3(ray["origin"])
	if is_lidar:
		var lidar: Dictionary = scene["lidar"]
		_add_lidar(DataLoader.to_vec3(lidar["origin"]), result["rays"], float(lidar.get("t_max", 10.0)))
	else:
		var dir := DataLoader.to_vec3(ray["direction"]).normalized()
		var length := float(ray.get("t_max", 50.0))
		if result["hit_id"] != null and result["t"] != null:
			length = float(result["t"])
		_add_segment(origin, dir, maxf(length, 0.05), 0.03, Color.YELLOW)
	bounds_min = bounds_min.min(origin)
	bounds_max = bounds_max.max(origin)

	if scene.has("goal"):
		var goal := DataLoader.to_vec3(scene["goal"])
		_add_goal(goal)
		bounds_min = bounds_min.min(goal)
		bounds_max = bounds_max.max(goal)
	if scene.has("robot"):
		_add_robot(scene["robot"], step)

	if new_scenario:
		var center := (bounds_min + bounds_max) * 0.5
		var ext := bounds_max - bounds_min
		_cam3d.focus(center, maxf(ext.x, ext.z) * 1.1 + 3.0)
	_fit_cam2d(bounds_min, bounds_max)
	_hud.show_result(result, scene["boxes"].size())

func _fit_cam2d(bmin: Vector3, bmax: Vector3):
	var center := (bmin + bmax) * 0.5
	var ext := bmax - bmin
	var viewport_size := get_viewport().get_visible_rect().size
	var aspect := viewport_size.x / viewport_size.y
	_cam2d.size = maxf(ext.z, ext.x / aspect) * 1.2 + 2.0
	_cam2d.position = Vector3(center.x, 100.0, center.z)

func _add_box(id: String, bmin: Vector3, bmax: Vector3, color: Color):
	var mesh := BoxMesh.new()
	mesh.size = bmax - bmin
	var mat := StandardMaterial3D.new()
	mat.albedo_color = color
	mat.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	mesh.material = mat
	var node := MeshInstance3D.new()
	node.mesh = mesh
	node.position = (bmin + bmax) * 0.5
	node.name = id
	_world.add_child(node)

# Thanh mảnh từ origin theo hướng dir, dài length (dùng cho tia đơn và mũi tên robot).
func _add_segment(origin: Vector3, dir: Vector3, length: float, thickness: float, color: Color):
	var mesh := BoxMesh.new()
	mesh.size = Vector3(thickness, thickness, length)
	mesh.material = _flat_material(color)
	var node := MeshInstance3D.new()
	node.mesh = mesh
	_world.add_child(node)
	var mid := origin + dir * length * 0.5
	var up := Vector3.UP if abs(dir.y) < 0.99 else Vector3.RIGHT
	node.look_at_from_position(mid, mid + dir, up)

func _flat_material(color: Color) -> StandardMaterial3D:
	var mat := StandardMaterial3D.new()
	mat.albedo_color = color
	mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	return mat

func _vertex_color_material() -> StandardMaterial3D:
	var mat := StandardMaterial3D.new()
	mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	mat.vertex_color_use_as_albedo = true
	return mat

# Cả chùm tia trong MỘT ImmediateMesh: đỏ = gần, xanh = xa. Điểm chạm vẽ bằng PRIMITIVE_POINTS.
func _add_lidar(origin: Vector3, rays: Array, t_max: float):
	if rays.is_empty():
		return
	var hit_points: Array = []
	var im := ImmediateMesh.new()
	im.surface_begin(Mesh.PRIMITIVE_LINES)
	for r in rays:
		var d := DataLoader.to_vec3(r["dir"])
		var t: float = t_max if r["t"] == null else float(r["t"])
		var c := Color.RED.lerp(Color.GREEN, clampf(t / t_max, 0.0, 1.0))
		im.surface_set_color(c)
		im.surface_add_vertex(origin)
		im.surface_set_color(c)
		im.surface_add_vertex(origin + d * t)
		if r["hit_id"] != null:
			hit_points.append(origin + d * t)
	im.surface_end()
	var node := MeshInstance3D.new()
	node.mesh = im
	node.material_override = _vertex_color_material()
	_world.add_child(node)

	if hit_points.is_empty():
		return
	var pm := ImmediateMesh.new()
	pm.surface_begin(Mesh.PRIMITIVE_POINTS)
	for p in hit_points:
		pm.surface_set_color(Color.WHITE)
		pm.surface_add_vertex(p)
	pm.surface_end()
	var pmat := _vertex_color_material()
	pmat.use_point_size = true
	pmat.point_size = 8.0
	var pnode := MeshInstance3D.new()
	pnode.mesh = pm
	pnode.material_override = pmat
	_world.add_child(pnode)

func _add_goal(pos: Vector3):
	var mesh := SphereMesh.new()
	mesh.radius = 0.25
	mesh.height = 0.5
	mesh.material = _flat_material(COLOR_GOAL)
	var node := MeshInstance3D.new()
	node.mesh = mesh
	node.position = pos
	_world.add_child(node)

func _add_robot(robot: Dictionary, step: int):
	var pos := DataLoader.to_vec3(robot["position"])
	var radius := float(robot.get("radius", 0.3))
	var heading := deg_to_rad(float(robot.get("heading_deg", 0.0)))
	var body := CylinderMesh.new()
	body.top_radius = radius
	body.bottom_radius = radius
	body.height = 0.5
	body.material = _flat_material(COLOR_ROBOT)
	var node := MeshInstance3D.new()
	node.mesh = body
	node.position = Vector3(pos.x, 0.25, pos.z)
	_world.add_child(node)
	var dir := Vector3(cos(heading), 0.0, sin(heading))   # khớp hợp đồng M0
	_add_segment(pos, dir, radius * 2.5, 0.06, Color.WHITE)
	_trail[step] = Vector3(pos.x, 0.05, pos.z)
	_add_trail(step)

func _add_trail(step: int):
	var keys := _trail.keys()
	keys.sort()
	var pts: Array = []
	for k in keys:
		if int(k) <= step:
			pts.append(_trail[k])
	if pts.size() < 2:
		return
	var im := ImmediateMesh.new()
	im.surface_begin(Mesh.PRIMITIVE_LINE_STRIP)
	for p in pts:
		im.surface_set_color(COLOR_TRAIL)
		im.surface_add_vertex(p)
	im.surface_end()
	var node := MeshInstance3D.new()
	node.mesh = im
	node.material_override = _vertex_color_material()
	_world.add_child(node)
