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

# The second set shares the first four models' materials and studio.
lime=mat('Citrus','96DB22',.24)
leaf=mat('Leaf light','AAFF28',.1,.2,1.9)
rose=mat('Rose enamel','E63763',.22)
salmon=mat('Coral light','FF6573',.1,.2,1.5)
pink=mat('Orchid','DD42BA',.3)
neon=mat('Pink light','FF4CBB',.1,.2,2)
periwinkle=mat('Periwinkle','7382FF',.26)
honey=mat('Gilt','FFCA32',.68,.22)
fire=mat('Hot core','FF4709',.1,.18,2.4)

def cut(p,r1,r2,h,m,n=8,r=(0,0,0),b=.012):
    bpy.ops.mesh.primitive_cone_add(vertices=n,radius1=r1,radius2=r2,depth=h,location=p)
    return finish(m,b,r)

# A rabbit-like field robot, with two independently canted radio ears.
start('creature')
box((0,0,-.55),(1.39,1.15,1.13),steel,.31)
box((0,-.14,-.58),(1.21,1.04,.87),ice,.25)
box((0,-.65,-.62),(.37,.1,.36),lime,.06,(0,pi/4,0))
box((0,0,.26),(2.12,1.49,1.5),lime,.42)
box((0,-.58,.22),(1.92,.59,1.18),ink,.28)
box((0,-.7,.22),(1.75,.44,1),glass,.21)
for i in [-1,1]:
    box((i*.41,-.935,.28),(.18,.09,.38),leaf,.044)
    box((i*.65,-.898,.01),(.17,.067,.08),ice,.028)
    box((i*.56,.07,1.24),(.42,.43,1.08 if i==1 else .82),lime,.15,(0,i*.26,0))
    box((i*.6,-.148,1.34),(.21,.045,.58 if i==1 else .36),ink,.022,(0,i*.26,0))
    disc((i*1.04,0,.16),.32,.19,steel,side,16)
    disc((i*1.145,0,.16),.22,.05,leaf,side,16)
    box((i*.8,-.06,-.66),(.43,.64,.76),lime,.19,(0,-i*.25,0))
    box((i*.45,-.18,-1.12),(.63,.86,.43),ink,.16)
    box((i*.45,-.39,-1.08),(.57,.58,.32),lime,.13)
box((0,-.936,.014),(.21,.05,.083),leaf,.023)

# A sample block in an open scanner frame, with exposed crystal inclusions.
start('prism')
box((0,0,0),(1.96,1.96,1.96),steel,.14)
for a,b,r in [(-.44,.37,.31),(.26,.06,.43),(-.28,-.43,.22),(.54,-.54,.18),(.42,.59,.14)]:
    for p,rot in [((a,-.985,b),front),((-.985,a,b),(0,-pi/2,0)),
                  ((.985,-a,b),side),((a,b,.985),(0,0,0))]:
        cut(p,r,r*.57,.17,orange,5,rot)
        d=Vector(p)
        d=[v*1.087 if abs(v)>.98 else v for v in d]
        cut(d,r*.56,r*.29,.09,amber,5,rot)
for i in [-1,1]:
    for j in [-1,1]:
        for k in [-1,1]:
            box((i*.932,j*.932,k*.932),(.51,.51,.51),ink,.082)
            for axis_i in range(3):
                p=[i*1.11,j*1.11,k*1.11]
                p[axis_i]*=.74
                size=[.151]*3
                size[axis_i]=.7
                box(p,size,gold,.04)
        bar((i*1.036,j*1.036,-.74),(i*1.036,j*1.036,.74),.036,amber)
    box((0,i*1.025,-.18),(2.17,.071,.043),amber,.017)
    box((i*1.025,0,-.18),(.071,2.17,.043),amber,.017)

# Loot pedestal with a brilliant-cut sunstone and twin stacks of coins.
start('loot')
disc((0,0,-1.01),1.26,.24,ink,n=12,b=.055)
disc((0,0,-.86),1.17,.089,honey,n=12)
disc((0,0,-.76),1.1,.16,steel,n=12)
ring((0,0,-.674),.69,.048,amber)
cut((0,0,.28),.012,.98,1.086,gold,8,b=.009)
cut((0,0,.852),.98,.98,.066,amber,8)
cut((0,0,1.068),.98,.579,.38,honey,8,b=.009)
cut((0,0,1.258),.51,.49,.032,amber,8)
for i in [-1,1]:
    for j in range(3 if i==-1 else 2):
        disc((i*.81,-.58,-.59+j*.142),.41,.138,honey,n=16)
        disc((i*.81,-.58,-.524+j*.142),.315,.026,gold,n=16)
    box((i*.81,-.58,-.485+(.284 if i==-1 else .142)),(.24,.24,.05),amber,.018,(0,0,.7))
for x,y,z,t in [(1.13,.14,.26,.23),(-.89,-.64,1.04,.16),(-1.11,.02,.08,.105)]:
    for a in [-1,1]:
        cut((x,y,z+a*t*.5),t*.56 if a==1 else 0,0 if a==1 else t*.56,t,white,4,b=.002)

# Ventilated containment cage with a suspended incandescent core.
start('cage')
for k in [-1,1]:
    z=k*.99
    box((0,0,z),(2.22,2.22,.29),ink,.075)
    box((0,0,z+k*.16),(1.95,1.95,.105),steel,.045)
    disc((0,0,z+k*.24),.83,.13,ink,n=8)
    ring((0,0,z+k*.306),.574,.052,fire)
    disc((0,0,z+k*.31),.42,.09,orange,n=8)
    for i in [-1,1]:
        for j in [-1,1]:
            box((i*.947,j*.947,z),(.445,.445,.414),orange,.079)
            disc((i*.95,j*1.169,z),.079,.054,rim,front,8,.01)
for i in [-1,1]:
    for j in [-1,1]:
        box((i*.94,j*.94,0),(.21,.21,1.83),steel)
        box((i*.95,j*.397,0),(.15,.15,1.78),steel)
        box((j*.397,i*.95,0),(.15,.15,1.78),steel)
        box((i*.95,j*.95,0),(.29,.29,.26),gold)
bpy.ops.mesh.primitive_ico_sphere_add(subdivisions=2,radius=.639,location=(0,0,0))
finish(fire,.008,(0,0,0))
ring((0,0,0),.761,.063,amber,(.37,-.43,.24))
for i in [-1,1]:
    box((i*.219,-.606,.063),(.174,.113,.265),white,.04,(0,-i*.27,0))

# A rose stone shrine with a triangular pediment and a radiant doorway.
start('temple')
for j,m in enumerate([ink,pink,lilac]):
    box((0,0,-1.05+j*.165),(2.89-j*.24,2.32-j*.18,.18),m,.055)
box((0,.24,-.05),(1.47,1.08,1.29),violet,.09)
box((0,-.33,-.069),(.78,.117,1.18),ink,.042)
box((0,-.413,-.07),(.52,.063,.95),neon,.026)
for i in [-1,1]:
    for j in [-1,1]:
        p=(i*.941,j*.696)
        cut((*p,-.069),.173,.14,1.2,ice,12)
        for z in [-.554,.442]:
            box((*p,z),(.458,.424,.185),pink,.035)
            disc((*p,z+(.135 if z<0 else -.135)),.198,.099,honey,n=12)
box((0,0,.57),(2.71,2.01,.213),pink)
box((0,0,.699),(2.82,2.07,.091),neon,.024)
for j in range(5):
    box((0,0,.796+j*.114),(2.57-j*.493,1.9,.13),violet if j%2==0 else pink,.033)
for i in [-1,1]:
    box((i*.67,0,1.06),(1.562,2.08,.16),lilac,.036,(0,i*.434,0))
box((0,-1.029,.98),(.365,.15,.365),honey,.035,(0,pi/4,0))
box((0,-1.117,.98),(.196,.054,.196),neon,.017,(0,pi/4,0))

# Twin illuminated direction arrows, mounted on a survey mast.
start('signpost')
disc((0,0,-1.223),.877,.211,ink,n=8)
disc((0,0,-1.074),.716,.121,rose,n=8)
disc((0,0,-.929),.473,.21,steel,n=8)
disc((0,0,.099),.2,2.36,rim,n=12)
for i in [-1,1]:
    z=.226+i*.433
    box((0,-.142,z),(1.966,.287,.583),rose,.066)
    box((i*.989,-.142,z),(.538,.266,.538),rose,.051,(0,pi/4,0))
    box((0,-.295,z),(1.769,.062,.386),ink,.026)
    for j in [-1,1]:
        box((i*.834,-.336,z+j*.142),(.477,.058,.104),salmon,.024,(0,i*j*.694,0))
    for j in [0,1]:
        box((-i*.176,-.335,z+.077-j*.154),(1.094-j*.345,.03,.067),ice,.014)
    disc((-i*.768,-.348,z),.075,.042,salmon,front,12)
disc((0,0,1.185),.335,.287,steel,n=12)
disc((0,0,1.38),.249,.191,salmon,n=16)
disc((0,0,1.504),.273,.069,ink,n=12)

# A pocket console with a tiny equalizer, rotary encoders and a chunky handle.
start('console')
box((0,0,0),(2.586,1.579,1.954),periwinkle,.25)
box((0,-.711,0),(2.382,.352,1.741),ink,.18)
box((0,-.874,.296),(2.063,.17,.849),steel,.096)
box((0,-.95,.296),(1.89,.103,.683),glass,.074)
for j,h in enumerate([.183,.342,.489,.312,.147,.289,.487,.401,.211]):
    box((-.733+j*.183,-1.011,.052+h/2),(.107,.047,h),cyan if j<5 else plasma,.017)
for i in [-1,1]:
    disc((i*.751,-.939,-.463),.334,.156,periwinkle,front,16)
    disc((i*.751,-1.023,-.463),.254,.149,rim,front,16)
    disc((i*.751,-1.103,-.463),.196,.06,steel,front,16)
    box((i*.699,-1.139,-.394),(.059,.035,.15),white,.015,(0,i*.615,0))
    for j in [-1,0,1]:
        box((i*1.291,j*.238,-.04),(.09,.104,.941),ink,.042)
    box((i*.685,0,1.096),(.216,.318,.471),steel)
    box((i*.829,0,-.977),(.569,.947,.174),ink)
box((0,0,1.337),(1.594,.323,.204),ink,.082)
for j in [-1,0,1]:
    box((j*.215,-.938,-.479),(.14,.155,.245),[cyan,periwinkle,plasma][j+1],.035)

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

scales=dict(scout=3.63,vault=3.99,relay=3.83,orbit=4.74,creature=4.05,
            prism=4.45,loot=3.68,cage=4.35,temple=4.35,signpost=3.69,console=4.08)
offsets=dict(relay=-.23,creature=-.17,signpost=-.09,console=-.08)
lights=[o for o in s.objects if o.type=='LIGHT']
for light in lights:
    light.location*=4
    light.data.size*=4
    light.data.energy*=16
for j,(name,obj) in enumerate(models.items()):
    obj.location=Vector(((j%4-(1.5 if j<8 else 1))*4.45,0,offsets.get(name,0)))
    obj.location+=Vector((0,5.25,12)).normalized()*((1-j//4)*4)
    obj.rotation_euler.z=.49
cam.data.ortho_scale=18.45
bpy.ops.object.select_all(action='DESELECT')
s.render.resolution_x,s.render.resolution_y=1600,1080
s.render.filepath='//lineup.png'
bpy.ops.wm.save_as_mainfile(filepath=str(out/'Terrible-Models.blend'))
if 'skip-lineup' not in args:
    render('lineup',1600,1080)
if 'proof' not in args:
    for light in lights:
        light.location/=4
        light.data.size/=4
        light.data.energy/=16
    for name,obj in models.items():
        if 'new-only' in args and name in ('scout','vault','relay','orbit'):
            continue
        for key,other in models.items():
            other.location=(0 if other==obj else 50,0,offsets.get(key,0))
        cam.data.ortho_scale=scales[name]
        for i in range(16):
            obj.rotation_euler.z=math.radians(-32+i*5)
            render(name+str(i),192,192)
