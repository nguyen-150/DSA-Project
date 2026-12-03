extends Node3D

func _ready():
	_add_axis(Vector3.RIGHT, Color.RED)    # trục X
	_add_axis(Vector3.UP, Color.GREEN)     # trục Y
	_add_axis(Vector3.BACK, Color.BLUE)    # trục Z

func _add_axis(dir: Vector3, color: Color, length := 5.0):
	var mesh := BoxMesh.new()
	mesh.size = Vector3.ONE * 0.04 + dir.abs() * length
	var mat := StandardMaterial3D.new()
	mat.albedo_color = color
	mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	mesh.material = mat
	var node := MeshInstance3D.new()
	node.mesh = mesh
	node.position = dir * length * 0.5
	add_child(node)
