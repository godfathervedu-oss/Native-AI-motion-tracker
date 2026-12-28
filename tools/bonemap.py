# Mixamo bone -> bone in movement_corrected.glb
MAP = {"Hips":"pelvis","Spine":"spine_01","Spine1":"spine_02","Spine2":"spine_03","Neck":"neck_01","Head":"Head"}
for side, s in (("Left","l"), ("Right","r")):
    for mixamo, ours in (("Shoulder","clavicle"),("Arm","upperarm"),("ForeArm","lowerarm"),("Hand","hand"),
                         ("UpLeg","thigh"),("Leg","calf"),("Foot","foot"),("ToeBase","ball")):
        MAP[side+mixamo] = f"{ours}_{s}"
MAP = {"mixamorig:"+k: v for k, v in MAP.items()}
