# -*- coding: utf-8 -*-
"""把图书馆 .blend 导出为 App 可用的 glTF 2.0 GLB（Y-up, 米）。

用法：
  "D:/Blender 4.3/blender.exe" -b "C:/Users/DELL/Documents/沧州交通学院图书馆1.blend" \
      -P tools/model/blender/export_library_glb.py

要点：
- 把 4 个 CURVE 与 2 个 FONT 转为 MESH，避免 WebView 里中文字体与曲线丢失。
- 应用修改器与变换，统一 Y-up (Blender Z-up -> glTF Y-up)。
- 不导出相机 / 灯光，材质用 Principled 线性色导出。
"""
import bpy
import os

HERE = os.path.dirname(os.path.abspath(__file__))
OUT_GLB = os.path.abspath(os.path.join(HERE, "..", "out", "campus.glb"))

# 地面 Plane 材质
plane = bpy.data.objects.get("Plane")
if plane and plane.data.materials:
    for m in plane.data.materials:
        if m:
            print("PLANE MAT", m.name, tuple(round(c, 3) for c in m.diffuse_color))

# 0) 取消所有集合的排除，保证 60_环境_桥树灯 等被 exclude 的集合也参与导出
def unexclude(lc):
    lc.exclude = False
    for ch in lc.children:
        unexclude(ch)
unexclude(bpy.context.view_layer.layer_collection)
bpy.context.view_layer.update()

# 1) 把非 MESH 的几何对象（CURVE/FONT/SURFACE/META）转成 MESH
to_convert = [o for o in bpy.data.objects
              if o.type in ('CURVE', 'FONT', 'SURFACE', 'META') and not o.hide_render]
bpy.ops.object.select_all(action='DESELECT')
for o in to_convert:
    print("CONVERT", o.name, o.type)
    o.select_set(True)
    bpy.context.view_layer.objects.active = o
    try:
        bpy.ops.object.convert(target='MESH')
    except Exception as e:
        print("  convert failed:", e)
    o.select_set(False)

# 2) 应用修改器（把 bevel / solidify 等烘焙进几何）
view_objs = set(bpy.context.view_layer.objects)
deps = bpy.context.evaluated_depsgraph_get()
for o in list(view_objs):
    if o.type != 'MESH' or o.hide_render or not o.modifiers:
        continue
    bpy.ops.object.select_all(action='DESELECT')
    o.select_set(True)
    bpy.context.view_layer.objects.active = o
    try:
        bpy.ops.object.modifier_apply(modifier=o.modifiers[0].name)
    except Exception as e:
        print("  modifier apply failed on", o.name, e)
    o.select_set(False)

# 3) 导出 GLB（只导出当前视图层内可见的 MESH）
bpy.ops.object.select_all(action='DESELECT')
for o in view_objs:
    if o.type == 'MESH' and not o.hide_render:
        o.select_set(True)

kw = dict(
    filepath=OUT_GLB,
    export_format='GLB',
    use_selection=True,
    export_yup=True,
    export_apply=True,
    export_texcoords=False,
    export_normals=True,
    export_tangents=False,
    export_materials='EXPORT',
    export_cameras=False,
    export_lights=False,
    export_extras=False,
    export_animations=False,
    export_skins=False,
    export_morph=False,
    export_draco_mesh_compression_enable=False,
)
try:
    bpy.ops.export_scene.gltf(**kw)
except TypeError as e:
    print("EXPORT KW ERROR", e)
    # 回退到最小参数集
    bpy.ops.export_scene.gltf(
        filepath=OUT_GLB,
        export_format='GLB',
        use_selection=True,
        export_yup=True,
    )

print("WROTE", OUT_GLB, os.path.getsize(OUT_GLB) if os.path.exists(OUT_GLB) else "MISSING")
