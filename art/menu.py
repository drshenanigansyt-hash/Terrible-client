"""Blender 4.2 background build: blender -b -t 8 -P art/menu.py -- build/menu
Render original, orthographic equipment miniatures. Add 'proof' for stills only.
"""
import bpy, math, sys
from mathutils import Vector
from pathlib import Path

args = sys.argv[sys.argv.index('--')+1:]
out = Path(args[0]).resolve()
out.mkdir(parents=True, exist_ok=True)
bpy.ops.wm.read_factory_settings(use_empty=True)
s = bpy.context.scene
s.render.engine = 'CYCLES'
s.cycles.samples = 18
s.cycles.use_denoising = True
s.cycles.max_bounces = 3
s.cycles.use_adaptive_sampling = False
s.render.film_transparent = True
s.render.image_settings.file_format = 'PNG'
s.render.image_settings.color_mode = 'RGBA'
s.render.resolution_percentage = 100
s.view_settings.view_transform = 'AgX'
s.view_settings.look = 'AgX - Medium High Contrast'
s.world = bpy.data.worlds.new('Studio')
s.world.use_nodes = True
s.world.node_tree.nodes['Background'].inputs[0].default_value = (.38,.45,.6,1)
s.world.node_tree.nodes['Background'].inputs[1].default_value = .52
pi = math.pi

def mat(name, rgb, metal=.2, rough=.32, power=0):
    m=bpy.data.materials.new(name)
    m.use_nodes=True
    c=tuple((int(rgb[i:i+2],16)/255)**2.2 for i in (0,2,4))+(1,)
    m.diffuse_color=c
    p=m.node_tree.nodes['Principled BSDF']
    for k,v in [('Base Color',c),('Metallic',metal),('Roughness',rough),
                ('Emission Color',c),('Emission Strength',power)]:
        p.inputs[k].default_value=v
    return m

ink=mat('Carbon','101426',.52)
steel=mat('Titanium','45516B',.65)
rim=mat('Machined edges','A6BDD4',.75)
ice=mat('Porcelain','DCECF8',.22)
glass=mat('Optical glass','0B183A',.8,.14)
blue=mat('Cobalt','2266D7',.36)
cyan=mat('Ice light','18DCFF',.15,.22,2.1)
orange=mat('Tangerine','FA6415',.25)
gold=mat('Amber','FFAC24',.32)
amber=mat('Pilot light','FFAB28',.1,.2,2.4)
violet=mat('Iris','772EEA',.24)
lilac=mat('Lilac','B791FF',.28)
plasma=mat('Ultraviolet','C054FF',.1,.23,2)
mint=mat('Seafoam','1EF1A1',.1,.24,1.3)
teal=mat('Jade','00A481',.33)
white=mat('White hot','DFFAFF',.1,.2,3)

models={}
def start(name):
    global root
    root=bpy.data.objects.new(name,None)
    s.collection.objects.link(root)
    models[name]=root

def finish(m,b,r):
    o=bpy.context.object
    o.name=root.name+' • '+m.name
    o.parent=root
    o.rotation_euler=r
    o.data.materials.append(m)
    if b:
        mod=o.modifiers.new('Soft edge','BEVEL')
        mod.width=b
        mod.segments=3
        mod.harden_normals=True
        o.modifiers.new('Face normals','WEIGHTED_NORMAL')
    return o

def box(p,d,m,b=.045,r=(0,0,0)):
    bpy.ops.mesh.primitive_cube_add(size=1, location=p)
    o=bpy.context.object
    for v in o.data.vertices:
        v.co=Vector([a*t for a,t in zip(v.co,d)])
    return finish(m,b,r)

front=(pi/2,0,0)
side=(0,pi/2,0)
def disc(p,rad,h,m,r=(0,0,0),n=32,b=.025):
    bpy.ops.mesh.primitive_cylinder_add(vertices=n,radius=rad,depth=h,location=p)
    return finish(m,b,r)

def ring(p,rad,thick,m,r=(0,0,0)):
    bpy.ops.mesh.primitive_torus_add(major_radius=rad,minor_radius=thick,location=p,
                                    major_segments=48,minor_segments=10)
    return finish(m,0,r)

def bar(a,b,r,m):
    a,b=Vector(a),Vector(b)
    v=b-a
    return disc((a+b)*.5,r,v.length,m,v.to_track_quat('Z','Y').to_euler(),12,.01)

# Scout helmet, floating cheek armour and an illuminated wraparound visor.
start('scout')
box((0,.03,.02),(2.14,1.89,2.05),ink,.44)
box((0,.05,.54),(2.26,1.99,1.21),ice,.32)
box((0,.08,1.115),(.46,1.5,.095),blue,.044)
box((0,-.96,.55),(2.11,.26,.38),blue,.1)
box((0,-.87,.05),(2.2,.6,.97),steel,.24)
box((0,-.99,.05),(2.12,.54,.81),glass,.21)
for i in [-1,1]:
    box((i*.52,-1.259,.09),(.81,.057,.14),cyan,.026,(0,-i*.18,0))
    box((i*.8,-.81,-.57),(.54,.65,.76),ice,.1,(0,-i*.28,0))
    for x,m,rad in [(1.072,ink,.53),(1.19,blue,.447),(1.255,cyan,.32),(1.29,steel,.24)]:
        disc((i*x,.01,.0),rad,.13,m,side,12)
    box((i*1.12,-.29,.54),(.14,.46,.17),blue)
box((0,-.92,-.72),(1.12,.54,.65),blue,.15)
box((0,-1.172,-.71),(.8,.16,.41),ink,.09)
for j in range(-2,3):
    box((j*.136,-1.256,-.71),(.058,.024,.22),rim,.01)
bar((-1.15,.32,.16),(-1.26,.45,1.2),.052,steel)
disc((-1.26,.45,1.2),.067,.14,cyan)

# Reinforced cargo capsule with a luminous central lock.
start('vault')
box((0,0,-.14),(2.61,1.96,1.65),ink,.19)
box((0,0,-.31),(2.65,2.02,.91),orange,.12)
box((0,0,.61),(2.7,2.09,.61),gold,.14)
box((0,0,.92),(1.38,1.3,.085),orange,.04)
box((0,0,.99),(.91,.34,.15),steel,.05)
box((0,0,1.06),(.56,.23,.05),ink,.02)
for i in [-1,1]:
    box((i*.97,0,0),(.31,2.16,2),steel,.09)
    for j in [-1,1]:
        for z in [.72,-.74]:
            box((i*1.15,j*.88,z),(.51,.48,.48),ink,.075)
            disc((i*1.13,j*1.117,z),.075,.05,rim,front,8,.01)
    box((i*1.32,0,-.2),(.08,1.13,.53),steel)
    for j in (-1,0,1):
        box((i*1.37,j*.26,-.2),(.04,.12,.33),ink,.02)
    box((i*.66,-1.013,.185),(.41,.073,.075),amber,.02)
    for j in range(3):
        box((i*(.43+.139*j),-1.026,-.49),(.074,.042,.25),gold,.012,(0,.38,0))
box((0,-1.065,.13),(.81,.29,.88),ink,.105)
disc((0,-1.22,.13),.35,.105,rim,front,8)
disc((0,-1.28,.13),.268,.09,glass,front,8)
box((0,-1.335,.14),(.24,.044,.24),amber,.02,(0,pi/4,0))

# Floating outpost with a parabolic antenna, a stair and lit windows.
start('relay')
for z,rad,h,m in [(-.98,.65,.32,ink),(-.78,1.01,.22,violet),(-.54,1.35,.34,steel),
                  (-.34,1.31,.09,plasma),(-.2,1.49,.21,ink)]:
    disc((0,0,z),rad,h,m,n=8,b=.044)
box((0,.08,.23),(1.83,1.35,.78),violet,.1)
box((0,.08,.66),(2,1.5,.19),lilac,.06)
box((0,-.61,.14),(.57,.16,.65),ink)
box((0,-.7,.1),(.38,.045,.53),plasma,.02)
for i in [-1,1]:
    box((i*.59,-.615,.3),(.45,.065,.19),plasma,.02)
    for j in [-1,0,1]:
        box((i*.923,.09+j*.34,.29),(.045,.17,.22),plasma,.01)
for j in range(3):
    box((0,-.8-j*.2,-.088-j*.085),(.77,.24,.14),rim,.02)
disc((-.26,0,.83),.25,.25,steel)
axis=Vector((.4,-.54,.74)).normalized()
origin=Vector((-.26,0,1))
tilt=axis.to_track_quat('Z','Y').to_euler()
for h,r,m in [(0,.26,steel),(.08,.44,violet),(.16,.59,ice),(.24,.68,lilac)]:
    disc(origin+axis*h,r,.095,m,tilt)
ring(origin+axis*.295,.61,.038,plasma,tilt)
bar(origin+axis*.25,origin+axis*.71,.047,ink)
disc(origin+axis*.715,.11,.14,plasma,tilt)
bar((.72,.5,.75),(.72,.5,1.42),.038,rim)
disc((.72,.5,1.42),.077,.15,plasma)

# Camera drone with a gimballed lens and four ducted rotors.
start('orbit')
box((0,0,.03),(1.63,1.46,1.41),ice,.31)
box((0,0,.45),(1.75,1.46,.44),teal,.19)
box((0,0,.731),(.62,.85,.1),steel)
for i in [-1,1]:
    for j in [-1,1]:
        p=(i*1.29,j*.88,.45)
        bar((i*.51,j*.22,.25),p,.115,ink)
        ring(p,.514,.085,steel)
        ring((p[0],p[1],.509),.494,.034,mint)
        disc(p,.13,.2,ink)
        box(p,(.88,.124,.05),rim,.022,(0,0,i*j*.62))
    box((i*.854,-.1,.01),(.091,.71,.18),mint)
    bar((i*.62,0,-.43),(i*.83,0,-.95),.079,steel)
    box((i*.83,0,-.95),(.19,1.05,.17),ink,.08)
for y,rad,m in [(-.65,.69,ink),(-.8,.59,steel),(-.91,.52,mint),(-.99,.433,glass),
                (-1.068,.3,teal),(-1.12,.21,glass)]:
    disc((0,y,-.066),rad,.17,m,front)
disc((-.093,-1.214,.051),.074,.023,white,front)

def aim(o,point):
    o.rotation_euler=(Vector(point)-o.location).to_track_quat('-Z','Y').to_euler()

for p,size,power,col in [((-3,-4,6),4,760,(1,.94,.88)),((5,-2,3),4,470,(.64,.8,1)),
                         ((0,3,4),3,980,(.65,.79,1)),((-2,-4,-1),3,125,(.61,.7,1))]:
    bpy.ops.object.light_add(type='AREA',location=p)
    o=bpy.context.object
    o.data.energy=power
    o.data.shape='DISK'
    o.data.size=size
    o.data.color=col
    aim(o,(0,0,0))
bpy.ops.object.camera_add(location=(0,-12,5.25))
cam=bpy.context.object
s.camera=cam
cam.data.type='ORTHO'
aim(cam,(0,0,0))
def render(name,w,h):
    s.render.resolution_x=w
    s.render.resolution_y=h
    s.render.filepath=str(out/(name+'.png'))
    bpy.ops.render.render(write_still=True)

for j,(name,obj) in enumerate(models.items()):
    obj.location=((j-1.5)*4.45,0,-.23 if name=='relay' else 0)
    obj.rotation_euler.z=.49
cam.data.ortho_scale=18.45
bpy.ops.object.select_all(action='DESELECT')
s.render.resolution_x,s.render.resolution_y=1920,480
s.render.filepath='//lineup.png'
bpy.ops.wm.save_as_mainfile(filepath=str(out/'Terrible-Models.blend'))
render('lineup',1920,480)
if 'proof' not in args:
    for name,obj in models.items():
        for other in models.values():
            other.location.x=0 if other==obj else 50
        cam.data.ortho_scale={'scout':3.63,'vault':3.99,'relay':3.83,'orbit':4.74}[name]
        for i in range(16):
            obj.rotation_euler.z=math.radians(-32+i*5)
            render(name+str(i),192,192)
