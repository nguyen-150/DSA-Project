class_name OrbitCamera
extends Camera3D

var target := Vector3.ZERO   # tâm cảnh mà camera nhìn vào
var distance := 12.0
var yaw := deg_to_rad(35.0)
var pitch := deg_to_rad(25.0)

const ROTATE_SPEED := 0.005
const ZOOM_STEP := 1.1

func _ready():
	_update_transform()

func focus(center: Vector3, dist: float, pitch_deg := 50.0):
	target = center
	distance = dist
	pitch = deg_to_rad(pitch_deg)
	_update_transform()

func _unhandled_input(event):
	if event is InputEventMouseMotion and Input.is_mouse_button_pressed(MOUSE_BUTTON_LEFT):
		yaw -= event.relative.x * ROTATE_SPEED
		pitch = clamp(pitch + event.relative.y * ROTATE_SPEED, deg_to_rad(-89.0), deg_to_rad(89.0))
		_update_transform()
	elif event is InputEventMouseButton and event.pressed:
		if event.button_index == MOUSE_BUTTON_WHEEL_UP:
			distance = max(1.0, distance / ZOOM_STEP)
			_update_transform()
		elif event.button_index == MOUSE_BUTTON_WHEEL_DOWN:
			distance *= ZOOM_STEP
			_update_transform()

func _update_transform():
	var dir := Vector3(cos(pitch) * sin(yaw), sin(pitch), cos(pitch) * cos(yaw))
	position = target + dir * distance
	look_at(target, Vector3.UP)
