# -*- coding: utf-8 -*-
"""分析图书馆 .blend 的世界坐标包围盒、朝向、材质与对象分组，供导出与取景使用。"""
import bpy
from mathutils import Vector
from collections import Counter

deps = bpy.context.evaluated_depsgraph_get()

def world_bbox(objs):
    mn = Vector((1e9, 1e9, 1e9))
    mx = Vector((-1e9, -1e9, -1e9))
    n = 0
    for o in objs:
        if o.type not in ('MESH', 'CURVE', 'FONT', 'SURFACE', 'META'):
            continue
        ev = o.evaluated_get(deps)
        try:
            mesh = ev.to_mesh()
        except Exception:
            continue
        if mesh is None:
            continue
        mw = o.matrix_world
        for v in mesh.vertices:
            p = mw @ v.co
            for i in range(3):
                if p[i] < mn[i]: mn[i] = p[i]
                if p[i] > mx[i]: mx[i] = p[i]
            n += 1
        ev.to_mesh_clear()
    return mn, mx, n

all_visible = [o for o in bpy.data.objects if not o.hide_render]
mn, mx, nv = world_bbox(all_visible)
print("=== ALL ===")
print("MIN", tuple(round(x, 2) for x in mn))
print("MAX", tuple(round(x, 2) for x in mx))
print("SIZE", tuple(round(x, 2) for x in (mx - mn)))
print("VERTS", nv)

# 排除大地板 Plane
big = [o for o in all_visible if o.type in ('MESH', 'CURVE', 'FONT', 'SURFACE', 'META')
       and (o.dimensions.x > 120 or o.dimensions.y > 120)]
print("=== BIG (>=120m) ===")
for o in big:
    print(" ", o.name, o.type, tuple(round(d, 2) for d in o.dimensions),
          tuple(round(v, 2) for v in o.location))

body = [o for o in all_visible if o not in big]
mn2, mx2, nv2 = world_bbox(body)
print("=== BODY (excl big) ===")
print("MIN", tuple(round(x, 2) for x in mn2))
print("MAX", tuple(round(x, 2) for x in mx2))
print("SIZE", tuple(round(x, 2) for x in (mx2 - mn2)))
print("VERTS", nv2)

# z 分布（判断楼层 / 地面高度）
zs = []
for o in body:
    if o.type in ('MESH', 'CURVE', 'FONT'):
        ev = o.evaluated_get(deps)
        try:
            mesh = ev.to_mesh()
            if mesh:
                mw = o.matrix_world
                for v in mesh.vertices:
                    zs.append((mw @ v.co).z)
            ev.to_mesh_clear()
        except Exception:
            pass
if zs:
    zs.sort()
    print("Z percentiles", [(p, round(zs[int((len(zs)-1)*p/100)], 2)) for p in (0, 1, 5, 50, 95, 99, 100)])

# 材质 & 贴图
imgs = [im.name for im in bpy.data.images if im.source == 'FILE']
print("IMAGES", len(imgs), imgs[:10])
print("MATERIALS", len(bpy.data.materials))
for m in list(bpy.data.materials)[:12]:
    col = tuple(round(c, 3) for c in m.diffuse_color)
    bs = None
    if m.use_nodes:
        for nd in m.node_tree.nodes:
            if nd.type == 'BSDF_PRINCIPLED':
                bs = tuple(round(c, 3) for c in nd.inputs['Base Color'].default_value)
    print("  MAT", m.name, "diffuse", col, "principled", bs)

# 灯光与相机
print("LIGHTS", [o.name for o in bpy.data.objects if o.type == 'LIGHT'])
print("CAMERAS", [o.name for o in bpy.data.objects if o.type == 'CAMERA'])
print("TYPES", Counter(o.type for o in bpy.data.objects))
