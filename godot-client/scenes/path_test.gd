extends Node

func _ready():
	var text = FileAccess.get_file_as_string("res://../shared-data/test.json")
	print("Noi dung: ", text)
	print("Ma loi: ", FileAccess.get_open_error())
