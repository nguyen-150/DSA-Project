extends Node3D

const DATA_PATH := "res://../shared-data/draft_example.json"

func _ready():
	var data := DataLoader.load_json(DATA_PATH)
	if data.is_empty():
		return
	for b in data["boxes"]:
		_add_box(int(b["id"]), DataLoader.to_vec3(b["min"]), DataLoader.to_vec3(b["max"]))
	var origin := DataLoader.to_vec3(data["ray"]["origin"])
	var dir := DataLoader.to_vec3(data["ray"]["dir"]).normalized()
	var res = data["result"]
	var length := 20.0
	if res["hit_id"] != null:
		length = float(res["t"])
	_add_ray(origin, dir, length)

func _add_box(id: int, bmin: Vector3, bmax: Vector3):
	var mesh := BoxMesh.new()
	mesh.size = bmax - bmin
	var mat := StandardMaterial3D.new()
	mat.albedo_color = Color(0.4, 0.6, 1.0, 0.45)
	mat.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	mesh.material = mat
	var node := MeshInstance3D.new()
	node.mesh = mesh
	node.position = (bmin + bmax) * 0.5
	node.name = "Box_%d" % id
	add_child(node)

func _add_ray(origin: Vector3, dir: Vector3, length: float):
	var mesh := BoxMesh.new()
	mesh.size = Vector3(0.03, 0.03, length)
	var mat := StandardMaterial3D.new()
	mat.albedo_color = Color.YELLOW
	mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	mesh.material = mat
	var node := MeshInstance3D.new()
	node.mesh = mesh
	add_child(node)
	var mid := origin + dir * length * 0.5
	var up := Vector3.UP if abs(dir.y) < 0.99 else Vector3.RIGHT
	node.look_at_from_position(mid, mid + dir, up)
