extends Node3D

const COLOR_HIT := Color(0.2, 0.9, 0.3, 0.85)
const COLOR_TESTED := Color(1.0, 0.65, 0.1, 0.6)
const COLOR_SKIPPED := Color(0.6, 0.6, 0.6, 0.25)
const COLOR_DEFAULT := Color(0.4, 0.6, 1.0, 0.45)

var _world: Node3D      # holds boxes and ray; cleared on every redraw
var _hud: VisualizerHUD
var _cam3d: Camera3D    # orbit camera that already exists in the scene
var _cam2d: Camera3D    # top-down orthographic camera, created in code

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
	load_scenario(DataLoader.DEFAULT_FOLDER)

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

func load_scenario(folder: String):
	var data := DataLoader.load_all(folder)
	if data.is_empty():
		return
	show_step(data)

func show_step(data: Dictionary):
	for child in _world.get_children():
		_world.remove_child(child)
		child.queue_free()
	var scene: Dictionary = data["scene"]
	var result: Dictionary = data["result"]
	var tested: Array = result["tested_box_ids"]
	var skipped: Array = result["skipped_box_ids"]
	var bounds_min := Vector3(INF, INF, INF)
	var bounds_max := Vector3(-INF, -INF, -INF)
	for b in scene["boxes"]:
		var id := str(b["id"])
		var bmin := DataLoader.to_vec3(b["min"])
		var bmax := DataLoader.to_vec3(b["max"])
		var color := COLOR_DEFAULT
		if id == str(result["hit_id"]):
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
	var dir := DataLoader.to_vec3(ray["direction"]).normalized()
	var length := float(ray.get("t_max", 50.0))
	if result["hit_id"] != null and result["t"] != null:
		length = float(result["t"])
	_add_ray(origin, dir, length)
	bounds_min = bounds_min.min(origin)
	bounds_max = bounds_max.max(origin)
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

func _add_ray(origin: Vector3, dir: Vector3, length: float):
	var mesh := BoxMesh.new()
	mesh.size = Vector3(0.03, 0.03, length)
	var mat := StandardMaterial3D.new()
	mat.albedo_color = Color.YELLOW
	mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	mesh.material = mat
	var node := MeshInstance3D.new()
	node.mesh = mesh
	_world.add_child(node)
	var mid := origin + dir * length * 0.5
	var up := Vector3.UP if abs(dir.y) < 0.99 else Vector3.RIGHT
	node.look_at_from_position(mid, mid + dir, up)
