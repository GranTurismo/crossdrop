# The 3D set for the v7 Reel: a desk, a laptop and a phone on a stand, with the real screen recordings on both
# displays (out/screens/*, baked by `node render.mjs screens`) and four photo cards that fly from the phone to the laptop.
# Everything is built from code on each run; nothing is animated with keyframes: `apply(t)` poses the scene for video time t.
#
#   Blender -b -P scene.py -- --frames 0,45,300 --scale 50 --samples 16 --out out/test     (stills to look at)
#   Blender -b -P scene.py -- --range 0 576 --step 1 --out out/frames                       (the film; run several in parallel)
#   Blender -b -P scene.py -- --anchors out/anchors.json                                    (2D positions for the text layer)
import bpy, bmesh, math, sys, os, json
from mathutils import Vector, Matrix, Quaternion

ROOT = os.path.dirname(os.path.abspath(__file__))
argv = sys.argv[sys.argv.index('--') + 1:] if '--' in sys.argv else []
def arg(k, d=None):
    return argv[argv.index('--' + k) + 1] if '--' + k in argv else d
def flag(k):
    return '--' + k in argv

TL = json.load(open(os.path.join(ROOT, 'out', 'timeline.json')))
FPS, DUR, EV = TL['FPS'], TL['DURATION'], TL['EV']
NFRAMES = round(FPS * DUR)

# ---------------------------------------------------------------- small maths
def clamp(x, a=0.0, b=1.0): return a if x < a else b if x > b else x
def ramp(t, t0, t1): return clamp((t - t0) / (t1 - t0))
def lerp(a, b, u): return a + (b - a) * u
def smooth(u): return u * u * u * (u * (u * 6 - 15) + 10)
def o_cubic(u): return 1 - (1 - u) ** 3
def io_cubic(u): return 4 * u ** 3 if u < 0.5 else 1 - (-2 * u + 2) ** 3 / 2
def o_back(u, s=1.4): return 1 + (s + 1) * (u - 1) ** 3 + s * (u - 1) ** 2
def V(*a): return Vector(a)

# ---------------------------------------------------------------- materials
def new_mat(name):
    m = bpy.data.materials.new(name)
    try: m.use_nodes = True
    except Exception: pass
    nt = m.node_tree
    nt.nodes.clear()
    out = nt.nodes.new('ShaderNodeOutputMaterial')
    b = nt.nodes.new('ShaderNodeBsdfPrincipled')
    nt.links.new(b.outputs['BSDF'], out.inputs['Surface'])
    return m, nt, b
def setin(node, name, value):
    if name in node.inputs:
        node.inputs[name].default_value = value
def pbr(name, color, metallic=0.0, rough=0.5, **extra):
    m, nt, b = new_mat(name)
    setin(b, 'Base Color', (*color, 1))
    setin(b, 'Metallic', metallic); setin(b, 'Roughness', rough)
    for k, v in extra.items(): setin(b, k, v)
    return m
def load_img(path, colorspace=None):
    img = bpy.data.images.load(path, check_existing=True)
    if colorspace:
        try: img.colorspace_settings.name = colorspace
        except Exception: pass
    return img
def screen_mat(name, strength=1.0):
    """A lit display: the image is emitted, a glossy glass surface reflects the room on top of it."""
    m, nt, b = new_mat(name)
    tex = nt.nodes.new('ShaderNodeTexImage'); tex.extension = 'EXTEND'; tex.interpolation = 'Cubic'
    setin(b, 'Base Color', (0.0, 0.0, 0.0, 1)); setin(b, 'Roughness', 0.16)
    setin(b, 'Specular IOR Level', float(arg('screen_spec', 0.07)))
    nt.links.new(tex.outputs['Color'], b.inputs['Emission Color'])
    setin(b, 'Emission Strength', strength)
    return m, tex
def photo_mat(name, path):
    m, nt, b = new_mat(name)
    tex = nt.nodes.new('ShaderNodeTexImage'); tex.image = load_img(path); tex.extension = 'EXTEND'
    dim = nt.nodes.new('ShaderNodeMixRGB'); dim.blend_type = 'MULTIPLY'; dim.inputs['Fac'].default_value = 1.0
    dim.inputs['Color2'].default_value = (0.30, 0.30, 0.30, 1)
    nt.links.new(tex.outputs['Color'], dim.inputs['Color1'])
    nt.links.new(dim.outputs['Color'], b.inputs['Base Color'])
    nt.links.new(tex.outputs['Color'], b.inputs['Emission Color'])
    setin(b, 'Emission Strength', 0.78); setin(b, 'Roughness', 0.4); setin(b, 'Specular IOR Level', 0.25)
    return m
def wood_mat(name, base, scale):
    m, nt, b = new_mat(name)
    tc = nt.nodes.new('ShaderNodeTexCoord'); mp = nt.nodes.new('ShaderNodeMapping')
    mp.inputs['Scale'].default_value = (scale[0], scale[1], 1)
    mp.inputs['Rotation'].default_value = (0, 0, math.radians(90))
    nt.links.new(tc.outputs['UV'], mp.inputs['Vector'])
    def tex(suffix, cs=None):
        t = nt.nodes.new('ShaderNodeTexImage'); t.image = load_img(os.path.join(ROOT, 'assets', f'{base}_{suffix}.jpg'), cs)
        nt.links.new(mp.outputs['Vector'], t.inputs['Vector']); return t
    d = tex('Diffuse'); r = tex('Rough', 'Non-Color'); n = tex('nor_gl', 'Non-Color')
    hsv = nt.nodes.new('ShaderNodeHueSaturation'); hsv.inputs['Saturation'].default_value = 0.92; hsv.inputs['Value'].default_value = 0.96
    nt.links.new(d.outputs['Color'], hsv.inputs['Color']); nt.links.new(hsv.outputs['Color'], b.inputs['Base Color'])
    nt.links.new(r.outputs['Color'], b.inputs['Roughness'])
    nm = nt.nodes.new('ShaderNodeNormalMap'); nm.inputs['Strength'].default_value = 0.6
    nt.links.new(n.outputs['Color'], nm.inputs['Color']); nt.links.new(nm.outputs['Normal'], b.inputs['Normal'])
    return m

# ---------------------------------------------------------------- meshes
def rrect(w, h, r, seg=10):
    """Outline of a rounded rectangle centred on the origin, counter-clockwise."""
    r = min(r, w / 2 - 1e-6, h / 2 - 1e-6)
    pts = []
    for cx, cy, a0 in ((w / 2 - r, h / 2 - r, 0), (-w / 2 + r, h / 2 - r, 90), (-w / 2 + r, -h / 2 + r, 180), (w / 2 - r, -h / 2 + r, 270)):
        for i in range(seg + 1):
            a = math.radians(a0 + 90 * i / seg)
            pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
    return pts
def finish(bm, name, mat, smooth_deg=38):
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    for f in bm.faces: f.smooth = True
    for e in bm.edges:
        if len(e.link_faces) == 2 and e.calc_face_angle(0) > math.radians(smooth_deg): e.smooth = False
    me = bpy.data.meshes.new(name); bm.to_mesh(me); bm.free()
    ob = bpy.data.objects.new(name, me); bpy.context.scene.collection.objects.link(ob)
    if mat: me.materials.append(mat)
    return ob
def rbox(name, w, d, h, r, mat, bevel=0.0012, seg=10, shift=(0, 0, 0), bseg=3):
    """A slab: rounded outline (w x d) extruded to h, rims softened. Sits on z = 0 unless shifted."""
    bm = bmesh.new()
    vs = [bm.verts.new((x, y, 0)) for x, y in rrect(w, d, r, seg)]
    face = bm.faces.new(vs)
    ret = bmesh.ops.extrude_face_region(bm, geom=[face])
    top = [g for g in ret['geom'] if isinstance(g, bmesh.types.BMVert)]
    bmesh.ops.translate(bm, vec=(0, 0, h), verts=top)
    if bevel > 0:
        rim = [e for e in bm.edges if abs(e.verts[0].co.z - e.verts[1].co.z) < 1e-9]
        bmesh.ops.bevel(bm, geom=rim, offset=min(bevel, h * 0.45), offset_type='OFFSET', segments=bseg, profile=0.5, affect='EDGES')
    bmesh.ops.translate(bm, vec=shift, verts=bm.verts)
    return finish(bm, name, mat)
def rplane(name, w, h, r, mat, seg=10, z=0.0, shift=(0, 0)):
    """A flat rounded rectangle facing +Z with UVs over its bounding box."""
    bm = bmesh.new(); uv = bm.loops.layers.uv.new('UVMap')
    vs = [bm.verts.new((x + shift[0], y + shift[1], z)) for x, y in rrect(w, h, r, seg)]
    f = bm.faces.new(vs)
    for l in f.loops:
        l[uv].uv = ((l.vert.co.x - shift[0] + w / 2) / w, (l.vert.co.y - shift[1] + h / 2) / h)
    return finish(bm, name, mat)
def child(ob, parent, loc=(0, 0, 0)):
    ob.parent = parent; ob.matrix_parent_inverse = Matrix.Identity(4); ob.location = loc
    return ob
def upright(tilt_deg, yaw_deg=0.0):
    """Rotation for a slab modelled lying in XY (front face +Z, 'up' = +Y) so that it stands, leaning back by tilt."""
    t = math.radians(tilt_deg); s, c = math.sin(t), math.cos(t)
    R = Matrix(((1, 0, 0), (0, s, -c), (0, c, s)))          # columns: X, up = (0, s, c), normal = (0, -c, s)
    return Matrix.Rotation(math.radians(yaw_deg), 3, 'Z') @ R

# ---------------------------------------------------------------- the set
def build():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    sc = bpy.context.scene
    S = {}

    alu = pbr('alu', (0.80, 0.81, 0.83), metallic=1.0, rough=0.34)
    alu_dark = pbr('alu_dark', (0.30, 0.31, 0.33), metallic=1.0, rough=0.38)
    glass = pbr('glass', (0.004, 0.004, 0.005), rough=0.07)
    keys = pbr('keys', (0.012, 0.012, 0.014), rough=0.72, **{'Specular IOR Level': 0.18})
    well = pbr('well', (0.016, 0.016, 0.018), rough=0.75, **{'Specular IOR Level': 0.15})
    pad = pbr('pad', (0.74, 0.75, 0.77), metallic=1.0, rough=0.22)
    graphite = pbr('graphite', (0.045, 0.047, 0.052), metallic=0.9, rough=0.28)
    white = pbr('paper', (0.95, 0.95, 0.94), rough=0.5)
    card_white = pbr('card_white', (0.42, 0.42, 0.42), rough=0.5, **{'Emission Color': (1, 1, 1, 1), 'Emission Strength': 0.55})
    ceramic = pbr('ceramic', (0.92, 0.90, 0.86), rough=0.25)
    coffee = pbr('coffee', (0.05, 0.025, 0.012), rough=0.15)
    S['mat_alu'] = alu

    # desk
    bm = bmesh.new(); uv = bm.loops.layers.uv.new('UVMap')
    W, D = 3.2, 2.2
    f = bm.faces.new([bm.verts.new(p) for p in ((-W / 2, -D / 2, 0), (W / 2, -D / 2, 0), (W / 2, D / 2, 0), (-W / 2, D / 2, 0))])
    for l in f.loops: l[uv].uv = (l.vert.co.x / W + 0.5, l.vert.co.y / D + 0.5)
    desk = finish(bm, 'desk', wood_mat('wood', arg('wood', 'oak_veneer_01'), (D / 1.1, W / 1.1)))

    # ---- laptop
    LW, LD, BH, LT = 0.3126, 0.2212, 0.0105, 0.0046
    base = rbox('lap_base', LW, LD, BH, 0.011, alu, bevel=0.0016)
    base.location = (0, 0.02, 0)
    child(rplane('kb_well', 0.2795, 0.115, 0.004, well), base, (0, 0.0415, BH + 0.00005))
    # keys: one mesh
    bm = bmesh.new()
    U, PY, GAP, KH = 0.019, 0.0188, 0.0026, 0.0009
    rows = [[14.5 / 14] * 14, [1] * 13 + [1.5], [1.5] + [1] * 13, [1.75] + [1] * 11 + [1.75], [2.25] + [1] * 10 + [2.25], [1, 1, 1, 1.25, 5, 1.25, 1, 1, 1, 1]]
    y = 0.0415 + 0.115 / 2 - 0.003
    for ri, row in enumerate(rows):
        kh = 0.0115 if ri == 0 else PY
        x = -14.5 * U / 2
        for u in row:
            w = u * U - GAP; h = kh - GAP
            ret = bmesh.ops.create_cube(bm, size=1.0)
            bmesh.ops.scale(bm, vec=(w, h, KH), verts=ret['verts'])
            bmesh.ops.translate(bm, vec=(x + u * U / 2, y - kh / 2, BH + KH / 2 + 0.0001), verts=ret['verts'])
            x += u * U
        y -= kh
    bmesh.ops.bevel(bm, geom=list(bm.edges), offset=0.00035, segments=2, profile=0.5, affect='EDGES')
    child(finish(bm, 'kb_keys', keys), base, (0, 0, 0))
    child(rplane('trackpad', 0.128, 0.079, 0.006, pad), base, (0, -0.064, BH + 0.00008))

    TILT_LID = 16.0
    lid = rbox('lap_lid', LW, LD, LT, 0.011, alu, bevel=0.0012, shift=(0, LD / 2, -LT))
    hinge = V(0, 0.02 + LD / 2 - 0.0035, BH + 0.0015)
    lid.matrix_world = Matrix.Translation(hinge) @ upright(TILT_LID).to_4x4()
    child(rplane('lap_bezel', LW - 0.0016, LD - 0.0016, 0.0102, glass), lid, (0, LD / 2, 0.00012))
    DW, DH, CHIN = 0.3026, 0.2032, 0.0135
    mac_mat, mac_tex = screen_mat('mac_screen', 1.0)
    child(rplane('lap_display', DW, DH, 0.0035, mac_mat), lid, (0, CHIN + DH / 2, 0.0003))
    S['mac_tex'] = mac_tex; S['lid'] = lid
    hbar = rbox('lap_hinge', LW - 0.07, 0.008, 0.006, 0.003, alu_dark, bevel=0.001)
    hbar.location = (0, 0.02 + LD / 2 - 0.004, BH - 0.0025)
    # points on the laptop display, world space
    Ml = lid.matrix_world
    S['lap_center'] = Ml @ V(0, CHIN + DH / 2, 0.0003)
    S['lap_normal'] = (Ml.to_3x3() @ V(0, 0, 1)).normalized()
    S['lap_up'] = (Ml.to_3x3() @ V(0, 1, 0)).normalized()
    S['lap_top'] = Ml @ V(0, LD, 0)

    # ---- phone on a stand
    PW, PH, PT = 0.0720, 0.1528, 0.0085
    TILT_PH, YAW_PH = 20.0, float(arg('yaw', 0))
    foot = V(float(arg('px', 0.0)), -0.275, 0.0045)                       # bottom centre of the phone's front face
    phone = rbox('phone', PW, PH, PT, 0.0105, graphite, bevel=0.0022, shift=(0, PH / 2, -PT), bseg=4)
    Rp = upright(TILT_PH, YAW_PH)
    phone.matrix_world = Matrix.Translation(foot) @ Rp.to_4x4()
    child(rplane('ph_glass', PW - 0.0022, PH - 0.0022, 0.0096, glass), phone, (0, PH / 2, 0.00008))
    SW, SH = 0.0668, 0.1490
    ph_mat, ph_tex = screen_mat('phone_screen', 1.0)
    child(rplane('ph_display', SW, SH, 0.0074, ph_mat), phone, (0, PH / 2, 0.00018))
    S['ph_tex'] = ph_tex
    child(rbox('stand_back', 0.062, 0.105, 0.004, 0.006, alu_dark, bevel=0.001, shift=(0, 0.105 / 2, -0.004)), phone, (0, -0.0035, -PT - 0.0004))
    plate = rbox('stand_base', 0.086, 0.098, 0.0045, 0.012, alu_dark, bevel=0.0012)
    plate.matrix_world = Matrix.Translation(foot + Rp @ V(0, 0, 0) + V(0, 0.030, -foot.z)) @ Matrix.Rotation(math.radians(YAW_PH), 4, 'Z')
    lip = rbox('stand_lip', 0.062, 0.006, 0.0042, 0.002, alu_dark, bevel=0.001)
    lip.matrix_world = Matrix.Translation(V(foot.x, foot.y - 0.0085, 0.0045)) @ Matrix.Rotation(math.radians(YAW_PH), 4, 'Z')
    Mp = phone.matrix_world
    S['ph_center'] = Mp @ V(0, PH / 2, 0.0002)
    S['ph_normal'] = (Mp.to_3x3() @ V(0, 0, 1)).normalized()
    S['ph_up'] = (Mp.to_3x3() @ V(0, 1, 0)).normalized()
    S['ph_right'] = (Mp.to_3x3() @ V(1, 0, 0)).normalized()
    S['ph_h'] = SH; S['ph_rot'] = Mp.to_quaternion()
    S['ph_point'] = lambda fx, fy: Mp @ V((fx - 0.5) * SW, PH / 2 + (0.5 - fy) * SH, 0.0002)   # fx, fy in 0..1 from the screen's top left

    # ---- props, far enough back to stay soft
    def lathe(name, prof, mat, steps=56):
        bm = bmesh.new(); rings = []
        for i in range(steps):
            a = 2 * math.pi * i / steps
            rings.append([bm.verts.new((r * math.cos(a), r * math.sin(a), z)) for r, z in prof])
        for i in range(steps):
            a, b = rings[i], rings[(i + 1) % steps]
            for j in range(len(prof) - 1):
                bm.faces.new((a[j], b[j], b[j + 1], a[j + 1]))
        bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-6)
        return finish(bm, name, mat, smooth_deg=50)
    mug = lathe('mug', [(0.0, 0.0), (0.036, 0.0), (0.0395, 0.003), (0.041, 0.012), (0.041, 0.090), (0.0400, 0.0935), (0.0385, 0.0935), (0.0372, 0.090), (0.0372, 0.012), (0.034, 0.008), (0.0, 0.008)], ceramic)
    mug.location = (0.245, 0.20, 0)
    cof = lathe('coffee', [(0.0, 0.078), (0.0372, 0.078)], coffee); cof.location = mug.location
    bpy.ops.mesh.primitive_torus_add(major_radius=0.026, minor_radius=0.0058, major_segments=48, minor_segments=16)
    handle = bpy.context.active_object; handle.name = 'mug_handle'; handle.data.materials.append(ceramic)
    for p in handle.data.polygons: p.use_smooth = True
    handle.matrix_world = Matrix.Translation(V(0.245 + 0.045, 0.20 + 0.012, 0.050)) @ Matrix.Rotation(math.radians(15), 4, 'Z') @ Matrix.Rotation(math.radians(90), 4, 'X') @ Matrix.Diagonal((0.85, 1.15, 1, 1))
    cover = pbr('notebook', (0.10, 0.19, 0.17), rough=0.6)
    nb = rbox('notebook', 0.148, 0.210, 0.014, 0.006, cover, bevel=0.0015)
    nb.matrix_world = Matrix.Translation(V(-0.275, 0.115, 0)) @ Matrix.Rotation(math.radians(-9), 4, 'Z')
    pages = rbox('pages', 0.144, 0.206, 0.0105, 0.004, white, bevel=0.0004)
    pages.matrix_world = Matrix.Translation(V(-0.2735, 0.115, 0.0018)) @ Matrix.Rotation(math.radians(-9), 4, 'Z')
    bpy.ops.mesh.primitive_cylinder_add(radius=0.0042, depth=0.142, vertices=24)
    pen = bpy.context.active_object; pen.name = 'pen'; pen.data.materials.append(alu_dark)
    for p in pen.data.polygons: p.use_smooth = True
    pen.matrix_world = Matrix.Translation(V(-0.262, 0.105, 0.0185)) @ Matrix.Rotation(math.radians(-24), 4, 'Z') @ Matrix.Rotation(math.radians(90), 4, 'X')

    # ---- photo cards
    CW, CH = 0.0620, 0.0827
    cards = []
    for i in range(4):
        back = rplane(f'card{i}', CW + 0.005, CH + 0.005, 0.0042, card_white)
        child(rplane(f'card{i}_photo', CW, CH, 0.0026, photo_mat(f'photo{i}', os.path.join(ROOT, 'media', 'photos', f'r{i + 1}.jpg'))), back, (0, 0, 0.00015))
        cards.append(back)
    S['cards'] = cards

    # ---- light
    world = bpy.data.worlds.new('world'); sc.world = world
    try: world.use_nodes = True
    except Exception: pass
    nt = world.node_tree; nt.nodes.clear()
    out = nt.nodes.new('ShaderNodeOutputWorld'); bg = nt.nodes.new('ShaderNodeBackground')
    env = nt.nodes.new('ShaderNodeTexEnvironment'); env.image = load_img(os.path.join(ROOT, 'assets', arg('hdri', 'brown_photostudio_02') + '.hdr'))
    tc = nt.nodes.new('ShaderNodeTexCoord'); mp = nt.nodes.new('ShaderNodeMapping')
    mp.inputs['Rotation'].default_value = (0, 0, math.radians(float(arg('hdri_rot', 0))))
    nt.links.new(tc.outputs['Generated'], mp.inputs['Vector']); nt.links.new(mp.outputs['Vector'], env.inputs['Vector'])
    nt.links.new(env.outputs['Color'], bg.inputs['Color']); nt.links.new(bg.outputs['Background'], out.inputs['Surface'])
    bg.inputs['Strength'].default_value = float(arg('hdri_strength', 0.5))
    for k, v in (('use_sun_shadow', True), ('sun_threshold', 8.0), ('sun_angle', math.radians(12))):
        if hasattr(world, k):
            try: setattr(world, k, v)
            except Exception: pass

    def area(name, loc, target, size, power, color=(1, 1, 1)):
        l = bpy.data.lights.new(name, 'AREA'); l.shape = 'DISK'; l.size = size; l.energy = power; l.color = color
        ob = bpy.data.objects.new(name, l); sc.collection.objects.link(ob)
        ob.matrix_world = Matrix.Translation(V(*loc)) @ (V(*target) - V(*loc)).to_track_quat('-Z', 'Y').to_matrix().to_4x4()
        return l
    area('key', (-0.95, 0.55, 0.80), (0.0, -0.10, 0.03), 0.38, float(arg('key', 210)), (1.0, 0.95, 0.88))
    fill = area('fill', (0.55, -0.95, 0.65), (0.0, -0.05, 0.08), 0.9, float(arg('rim', 35)), (0.92, 0.96, 1.0))
    fill.specular_factor = 0.0          # it must not show as a glare patch in the two displays

    # ---- camera
    cd = bpy.data.cameras.new('cam'); cam = bpy.data.objects.new('cam', cd); sc.collection.objects.link(cam)
    sc.camera = cam
    cd.sensor_fit = 'AUTO'; cd.sensor_width = 36; cd.clip_start = 0.02; cd.clip_end = 50
    cd.dof.use_dof = not flag('nodof')
    S['cam'] = cam

    # ---- render settings
    r = sc.render
    eng = [i.identifier for i in bpy.types.RenderSettings.bl_rna.properties['engine'].enum_items]
    try:
        r.engine = 'BLENDER_EEVEE'
    except TypeError:
        r.engine = next(e for e in ('BLENDER_EEVEE_NEXT',) if True)
    scale = int(arg('scale', 100))
    r.resolution_x, r.resolution_y, r.resolution_percentage = 1080, 1920, scale
    r.film_transparent = False
    ims = r.image_settings
    try: ims.media_type = 'IMAGE'
    except Exception: pass
    ims.file_format = 'JPEG'; ims.quality = 96
    ee = sc.eevee
    for k, v in (('taa_render_samples', int(arg('samples', 48))), ('use_raytracing', True), ('ray_tracing_method', 'SCREEN'),
                 ('use_shadows', True), ('shadow_ray_count', 2), ('shadow_step_count', 6), ('use_fast_gi', True),
                 ('fast_gi_method', 'GLOBAL_ILLUMINATION'), ('use_bokeh_jittered', True), ('bokeh_max_size', 80.0),
                 ('use_gtao', True), ('gi_diffuse_bounces', 2)):
        if hasattr(ee, k):
            try: setattr(ee, k, v)
            except Exception as e: print('eevee', k, e)
    if hasattr(ee, 'ray_tracing_options'):
        for k, v in (('resolution_scale', '1'), ('trace_max_roughness', 0.5), ('use_denoise', True)):
            try: setattr(ee.ray_tracing_options, k, v)
            except Exception as e: print('rt', k, e)
    vs = sc.view_settings
    views = []
    try: vs.view_transform = arg('view', 'Khronos PBR Neutral')
    except TypeError as e:
        print('view transform:', e); vs.view_transform = 'Standard'
    try: vs.look = 'None'
    except Exception: pass
    vs.exposure = float(arg('exposure', 0.0))
    print('engine', r.engine, '| engines', eng, '| view', vs.view_transform, '| views', views)
    return S

# ---------------------------------------------------------------- choreography
def loop_ramp(t, t0, t1):
    """ramp over [t0, t1] on the looping clock (t1 may exceed DUR)."""
    if t < t0 - 1e-9 and t + DUR <= t1 + 1e-9: t += DUR
    return ramp(t, t0, t1)

def poses(S):
    pc, pn, pu = S['ph_center'], S['ph_normal'], S['ph_up']
    lc = S['lap_center']
    P = {}
    # two-shot: laptop above, phone below; the first and the last thing the viewer sees
    P['two'] = dict(pos=V(0.045, -0.905, 0.555), tgt=V(0.0, -0.085, 0.085), lens=50, foc=pc.lerp(lc, 0.45), fstop=10.0)
    P['two0'] = dict(P['two'], pos=P['two']['pos'] + V(-0.012, -0.030, 0.016))
    # the laptop, with the photos in front of it
    P['lap'] = dict(pos=V(-0.035, -0.760, 0.445), tgt=V(0.0, 0.040, 0.112), lens=50, foc=lc + V(0, -0.08, 0), fstop=5.6)
    P['lap2'] = dict(pos=V(-0.055, -0.700, 0.420), tgt=V(0.0, 0.045, 0.116), lens=50, foc=lc + V(0, -0.08, 0), fstop=5.6)
    # the phone, square on; the look-at point follows the taps down the screen
    def ph(frac, dist, side=0.0):
        at = S['ph_point'](0.5, frac)
        return dict(pos=at + pn * dist + S['ph_right'] * side + pu * 0.012, tgt=at, lens=50, foc=at, fstop=2.8)
    P['ph_a'] = ph(0.40, 0.330, 0.020)
    P['ph_b'] = ph(0.52, 0.300, 0.012)
    P['ph_c'] = ph(0.60, 0.300, 0.004)
    return P

def mix_pose(a, b, u):
    return dict(pos=a['pos'].lerp(b['pos'], u), tgt=a['tgt'].lerp(b['tgt'], u), lens=lerp(a['lens'], b['lens'], u),
                foc=a['foc'].lerp(b['foc'], u), fstop=lerp(a['fstop'], b['fstop'], u))

def camera_at(S, P, t):
    T_WHIP, T_PULL, T_LAUNCH = EV['whip'], EV['pull'], EV['launch']
    if t >= T_LAUNCH - 0.10 or t < 0.95:                       # follow the photos from the phone up to the laptop
        p = mix_pose(P['two'], P['lap'], smooth(loop_ramp(t, T_LAUNCH - 0.10, DUR + 0.95)))
    elif t < T_WHIP:                                           # hold on the result, drifting in
        p = mix_pose(P['lap'], P['lap2'], ramp(t, 0.95, T_WHIP) ** 0.9)
    elif t < T_WHIP + 0.42:                                    # swing down to the phone
        p = mix_pose(P['lap2'], P['ph_a'], io_cubic(ramp(t, T_WHIP, T_WHIP + 0.42)))
    elif t < T_PULL:                                           # the three steps
        u1 = smooth(ramp(t, EV['tapPhotos'] - 0.15, EV['tapPhotos'] + 0.55))
        u2 = smooth(ramp(t, EV['picks'][3] - 0.2, EV['tapDone'] - 0.05))
        p = mix_pose(mix_pose(P['ph_a'], P['ph_b'], u1), P['ph_c'], u2)
    elif t < T_PULL + 0.9:                                     # back to the two-shot, quickly: the name goes over the wall
        p = mix_pose(P['ph_c'], P['two0'], smooth(ramp(t, T_PULL, T_PULL + 0.9)))
    else:                                                      # settle, waiting for the photos to leave
        p = mix_pose(P['two0'], P['two'], ramp(t, T_PULL + 0.9, T_LAUNCH - 0.10))
    # a breath of hand-held sway, periodic over the loop
    w = 2 * math.pi / DUR
    sway = V(math.sin(3 * w * t) * 0.0016 + math.sin(7 * w * t + 1.3) * 0.0007,
             math.sin(2 * w * t + 0.7) * 0.0012,
             math.sin(5 * w * t + 2.1) * 0.0012 + math.sin(4 * w * t) * 0.0008)
    cam = S['cam']
    pos = p['pos'] + sway
    q = (p['tgt'] - pos).to_track_quat('-Z', 'Y')
    cam.matrix_world = Matrix.Translation(pos) @ q.to_matrix().to_4x4()
    cam.data.lens = p['lens']
    fwd = (p['tgt'] - pos).normalized()
    cam.data.dof.focus_distance = max(0.05, (p['foc'] - pos).dot(fwd))
    cam.data.dof.aperture_fstop = p['fstop']
    return pos, q

def cards_at(S, t, cam_pos):
    """Each photo leaves the phone when the real send starts, arcs over and settles in front of the laptop,
    stays while 'Delivered' shows, then drops into the laptop as the camera turns away."""
    lc, ln, lu = S['lap_center'], S['lap_normal'], S['lap_up']
    src = S['ph_point'](0.5, 0.36)
    q_src = S['ph_rot']
    for i, ob in enumerate(S['cards']):
        t0 = EV['launch'] + 0.085 * i                       # leaves (loop clock)
        fly = 0.66
        u = loop_ramp(t, t0, t0 + fly) if (t >= t0 or t + DUR <= t0 + fly + 1e-9) else 0.0
        if t >= t0: u = ramp(t, t0, t0 + fly)
        elif t + DUR <= t0 + fly: u = ramp(t + DUR, t0, t0 + fly)
        else: u = 1.0 if t < EV['whip'] + 0.6 else 0.0
        # where it rests: a fan in front of the lower half of the laptop screen
        fx = (i - 1.5) * 0.071
        rest = lc + V(fx, 0, 0) + ln * (0.105 - abs(i - 1.5) * 0.008) - lu * (0.052 - abs(i - 1.5) * 0.004)
        look = (cam_pos - rest).normalized()
        q_rest = look.to_track_quat('Z', 'Y') @ Quaternion((0, 0, 1), math.radians([9, 3, -3, -9][i]))
        tt = t if t < DUR / 2 else t - DUR                  # seconds since the loop point for the bob
        bob = math.sin((tt - 0.3 * i) * 2.6) * 0.0022
        rest_b = rest + V(0, 0, bob)
        out = ramp(t, EV['whip'] - 0.10 + 0.03 * i, EV['whip'] + 0.20 + 0.03 * i) if t < DUR / 2 else 0.0
        if u <= 0.0 or out >= 1.0:
            ob.hide_render = True
            for c in ob.children: c.hide_render = True
            continue
        ob.hide_render = False
        for c in ob.children: c.hide_render = False
        e = io_cubic(u) * 0.35 + o_cubic(u) * 0.65
        mid = (src + rest_b) / 2 + V(0, 0, 0.115 + 0.012 * i) + V((i - 1.5) * 0.012, 0, 0)
        pos = (1 - e) ** 2 * src + 2 * (1 - e) * e * mid + e ** 2 * rest_b
        q = q_src.slerp(q_rest, smooth(u))
        spin = Quaternion((0, 0, 1), math.radians((1 - smooth(u)) * [-70, 45, -35, 60][i]))
        s = lerp(0.16, 1.0, o_cubic(ramp(u, 0, 0.75)))
        if out > 0:                                          # into the laptop
            k = io_cubic(out)
            pos = pos.lerp(lc + ln * 0.004, k); s *= lerp(1, 0.05, k)
        ob.matrix_world = Matrix.Translation(pos) @ (q @ spin).to_matrix().to_4x4() @ Matrix.Diagonal((s, s, s, 1))

_loaded = {}
def set_tex(node, path, key):
    old = _loaded.get(key)
    if old and old.filepath == path: return
    img = bpy.data.images.load(path)
    node.image = img
    if old: bpy.data.images.remove(old)
    _loaded[key] = img

def apply(S, P, t):
    f = min(NFRAMES - 1, int(round(t * FPS)))
    set_tex(S['ph_tex'], os.path.join(ROOT, 'out', 'screens', 'phone', f'{f:04d}.jpg'), 'ph')
    set_tex(S['mac_tex'], os.path.join(ROOT, 'out', 'screens', 'mac', f'{f:04d}.jpg'), 'mac')
    pos, q = camera_at(S, P, t)
    cards_at(S, t, pos)
    bpy.context.view_layer.update()

# ---------------------------------------------------------------- run
S = build()
P = poses(S)
sc = bpy.context.scene
if arg('anchors'):
    from bpy_extras.object_utils import world_to_camera_view
    pts = {'ph_top': S['ph_point'](0.5, 0.0), 'ph_bottom': S['ph_point'](0.5, 1.0), 'ph_center': S['ph_center'], 'lap_center': S['lap_center'], 'lap_top': S['lap_top']}
    rows = []
    for f in range(NFRAMES):
        camera_at(S, P, f / FPS); bpy.context.view_layer.update()
        row = {}
        for k, p in pts.items():
            c = world_to_camera_view(sc, S['cam'], p)
            row[k] = [round(c.x * 1080, 1), round((1 - c.y) * 1920, 1)]
        rows.append(row)
    json.dump(rows, open(os.path.join(ROOT, arg('anchors')), 'w'))
    print('anchors', len(rows))
else:
    if arg('frames'): frames = [int(x) for x in arg('frames').split(',')]
    else:
        a, b = (int(x) for x in argv[argv.index('--range') + 1: argv.index('--range') + 3])
        frames = list(range(a, b, int(arg('step', 1))))
    out = os.path.join(ROOT, arg('out', 'out/test'))
    os.makedirs(out, exist_ok=True)
    import time
    t0 = time.time()
    for n, f in enumerate(frames):
        dst = os.path.join(out, f'{f:04d}')
        if flag('skip') and os.path.exists(dst + '.jpg'): continue
        sc.frame_set(f)
        apply(S, P, f / FPS)
        sc.render.filepath = dst
        bpy.ops.render.render(write_still=True)
        print(f'FRAME {f} done ({n + 1}/{len(frames)}) {time.time() - t0:.1f}s', flush=True)
    if arg('save'): bpy.ops.wm.save_as_mainfile(filepath=os.path.join(ROOT, arg('save')))
