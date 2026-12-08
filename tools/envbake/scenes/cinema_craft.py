"""Geometry and finish library for the four large-screen cinemas. Dimensions are metres.
Coordinates here are (right, distance back from the projection plane, height)."""
import bpy
import math
from collections import defaultdict
from mathutils import Vector
from math import pi, sin, cos

MATERIALS = {}
def material(name, color, rough=.55, metal=0, grain=0, emission=(0,0), sheen=0):
    mat = bpy.data.materials.new(name)
    mat.diffuse_color = (*color,1)
    mat.use_nodes = True
    nt = mat.node_tree
    b = nt.nodes['Principled BSDF']
    b.inputs['Base Color'].default_value = (*color,1)
    b.inputs['Roughness'].default_value = rough
    b.inputs['Metallic'].default_value = metal
    b.inputs['Sheen Weight'].default_value = sheen
    if any(emission):
        mat['base_emission'],mat['house_emission']=emission
        b.inputs['Emission Color'].default_value=(*color,1)
        b.inputs['Emission Strength'].default_value=sum(emission)
    if grain:
        position = nt.nodes.new('ShaderNodeTexCoord')
        space=nt.nodes.new('ShaderNodeVectorMath'); space.operation='MULTIPLY'
        space.inputs[1].default_value = ((.21,3.8,1.4) if name in ('oiled oak','ipe') else (1,1,1))
        nt.links.new(position.outputs['Object'],space.inputs[0])
        noise=nt.nodes.new('ShaderNodeTexNoise')
        noise.inputs['Scale'].default_value=grain
        nt.links.new(space.outputs['Vector'],noise.inputs['Vector'])
        ramp=nt.nodes.new('ShaderNodeValToRGB')
        ramp.color_ramp.elements[0].color=(*(v*.61 for v in color),1)
        ramp.color_ramp.elements[1].color=(*(min(v*1.37,1) for v in color),1)
        nt.links.new(noise.outputs['Fac'],ramp.inputs[0]);nt.links.new(ramp.outputs[0],b.inputs['Base Color'])
        bump=nt.nodes.new('ShaderNodeBump');bump.inputs['Strength'].default_value=.17
        bump.inputs['Distance'].default_value=.008 if grain<55 else .0016
        nt.links.new(noise.outputs['Fac'],bump.inputs['Height']);nt.links.new(bump.outputs[0],b.inputs['Normal'])
    MATERIALS[name]=mat
    return mat

def palette():
    material('black masking',(.014,.013,.016),.93,grain=125,sheen=.09)
    material('screen',(.25,.27,.29),.86)
    material('iron',(.057,.068,.079),.43,.56)
    material('bronze',(.37,.185,.072),.38,.68,grain=46)
    material('brass',(.67,.395,.136),.28,.72)
    material('gunmetal',(.147,.19,.206),.37,.66)
    material('granite',(.12,.124,.125),.69,grain=16)
    material('carpet',(.082,.066,.064),.99,grain=175)
    material('charcoal felt',(.102,.104,.112),.86,grain=95,sheen=.25)
    material('graphite weave',(.083,.086,.098),.77,grain=155,sheen=.35)
    material('burgundy',(.29,.018,.035),.67,grain=105,sheen=.37)
    material('red velvet',(.46,.027,.041),.66,grain=145,sheen=.38)
    material('cognac leather',(.39,.133,.046),.49,grain=98,sheen=.13)
    material('moss linen',(.20,.27,.143),.73,grain=137,sheen=.22)
    material('oiled oak',(.43,.23,.104),.39,grain=6)
    material('ipe',(.25,.12,.057),.41,grain=5)
    material('deep enamel',(.028,.105,.137),.31,.47)
    material('verdigris',(.053,.17,.133),.39,.48,grain=30)
    material('cream opal',(.99,.65,.34),.30,.04,emission=(.04,3))
    material('warm guide',(.94,.55,.27),.38,emission=(.63,2.1))
    material('white practical',(.96,.81,.66),.35,emission=(.025,3.5))
    material('aqua guide',(.20,.75,.86),.38,emission=(.31,.9))
    material('projector glass',(.12,.24,.28),.17,.35,emission=(.18,0))
    material('ocean rock',(.066,.124,.13),.87,grain=5)
    material('kelp',(.054,.18,.13),.65)
    material('ray dorsum',(.083,.185,.20),.58)
    material('silver fish',(.45,.66,.67),.37,.33)
    material('fern',(.064,.21,.091),.58,grain=32)
    material('palm',(.125,.32,.126),.53,grain=30)
    material('leaf vein',(.31,.40,.121),.66)
    material('bark',(.22,.155,.077),.87,grain=35)
    material('slate',(.17,.199,.192),.6,grain=12)
    material('water channel',(.06,.19,.21),.18,.48)
    material('soil',(.068,.046,.029),.97,grain=22)

class Batch:
    def __init__(self,name):
        self.name=name; self.verts=[];self.faces=[];self.matids=[];self.smooth=[];self.slots=[]
    def part(self,points,faces,mat,smooth=False):
        n=len(self.verts)
        self.verts.extend(points)
        if mat not in self.slots:self.slots.append(mat)
        mi=self.slots.index(mat)
        for f in faces:
            self.faces.append(tuple(n+i for i in f));self.matids.append(mi);self.smooth.append(smooth)
    def mesh(self):
        # The x / depth / height design basis is left-handed in Blender. Reverse winding once.
        mesh=bpy.data.meshes.new(self.name)
        mesh.from_pydata([(x,-d,z) for x,d,z in self.verts],[],[f[::-1] for f in self.faces])
        for m in self.slots:mesh.materials.append(MATERIALS[m])
        mesh.polygons.foreach_set('material_index',self.matids)
        mesh.polygons.foreach_set('use_smooth',self.smooth)
        mesh.update()
        return mesh

def obj(name,mesh,collection):
    o=bpy.data.objects.new(name,mesh);collection.objects.link(o);return o

def box(g,center,size,m):
    x,d,z=center; a,b,c=[v*.5 for v in size]
    v=[(x+i*a,d+j*b,z+k*c) for k in (-1,1) for j in (-1,1) for i in (-1,1)]
    g.part(v,[(2,3,1,0),(4,5,7,6),(0,1,5,4),(1,3,7,5),(3,2,6,7),(2,0,4,6)],m)

def tube(g,path,r,m,sides=8,radii=None,smooth=True):
    pts=[Vector(p) for p in path]
    if len(pts)<2:return
    vs=[]
    old=None
    for i,p in enumerate(pts):
        axis=(pts[min(i+1,len(pts)-1)]-pts[max(0,i-1)]).normalized()
        if old is None:
            seed=Vector((0,0,1)) if abs(axis.z)<.88 else Vector((0,1,0))
            u=axis.cross(seed).normalized()
        else:
            u=(old-axis*old.dot(axis)).normalized()
        v=axis.cross(u).normalized(); old=u
        rr=radii[i] if radii else r
        vs += [tuple(p + rr*(u*cos(2*pi*j/sides)+v*sin(2*pi*j/sides))) for j in range(sides)]
    fs=[tuple(reversed(range(sides)))]
    for i in range(len(pts)-1):
        for j in range(sides):
            a=i*sides+j;b=i*sides+(j+1)%sides;fs.append((a,b,b+sides,a+sides))
    fs.append(tuple(range(len(vs)-sides,len(vs))));g.part(vs,fs,m,smooth)

def ring(g,center,radii,m,r=.035,segments=32,plane='xz'):
    x,d,z=center;a,b=radii;v=[]
    for i in range(segments+1):
        u,t=a*cos(2*pi*i/segments),b*sin(2*pi*i/segments)
        v.append((x+u,d,z+t) if plane=='xz' else (x+u,d+t,z) if plane=='xy' else (x,d+u,z+t))
    tube(g,v,r,m)

def ellipsoid(g,center,radii,m,n=12,k=6):
    x,y,z=center;a,b,c=radii
    vs=[(x,y,z-c)];fs=[]
    for i in range(1,k):
        lat=-pi/2+pi*i/k
        for j in range(n):
            ang=2*pi*j/n;vs.append((x+a*cos(lat)*cos(ang),y+b*cos(lat)*sin(ang),z+c*sin(lat)))
    vs.append((x,y,z+c))
    for j in range(n):
        fs.append((0,1+(j+1)%n,1+j))
        for i in range(k-2):
            a0=1+i*n+j;b0=1+i*n+(j+1)%n;fs.append((a0,b0,b0+n,a0+n))
        a0=1+(k-2)*n+j;b0=1+(k-2)*n+(j+1)%n;fs.append((a0,b0,len(vs)-1))
    g.part(vs,fs,m,True)

def rounded(w,h,r,n=4):
    pts=[]
    for cx,cy,start in [(w/2-r,h/2-r,0),(-w/2+r,h/2-r,90),(-w/2+r,-h/2+r,180),(w/2-r,-h/2+r,270)]:
        for i in range(n+1):
            ang=math.radians(start+90*i/n);pts.append((cx+r*cos(ang),cy+r*sin(ang)))
    return pts

def cushion(g,w,h,t,center,mat,vertical,lean=.0):
    x,d,z=center; outlines=[];vs=[]
    for f,k in [(-.5,.83),(-.42,.95),(-.25,1),(.22,1),(.42,.96),(.5,.82)]:
        ring2=rounded(w*k,h*k,min(.145*k,w*.25,h*.25),3);outlines.append(ring2)
        for u,v in ring2:
            vs.append((x+u,d+f*t+v*lean,z+v) if vertical else (x+u,d+v,z+f*t))
    count=len(outlines[0]);fs=[tuple(range(count-1,-1,-1))]
    for i in range(len(outlines)-1):
        for j in range(count):
            a=i*count+j;b=i*count+(j+1)%count;fs.append((a,b,b+count,a+count))
    fs.append(tuple(range(len(vs)-count,len(vs))))
    # On a vertical cushion (u,v) runs right/up and points toward -depth.
    if vertical:fs=[f[::-1] for f in fs]
    g.part(vs,fs,mat,True)

def seat_mesh(room):
    styles={
      'grand_format':('graphite weave','iron','charcoal felt'),
      'deco_palace':('red velvet','ipe','brass')}
    fabric,shell,trim=styles[room];g=Batch('upholstered chair')
    tube(g,[(0,.045,.07),(0,.045,.40)],.13,shell,10)
    box(g,(0,.045,.06),(.51,.52,.09),shell)
    cushion(g,.76,.70,.17,(0,-.018,.47),fabric,False)
    cushion(g,.79,.73,.16,(0,.31,.815),shell,True,.115)
    cushion(g,.75,.67,.14,(0,.236,.834),fabric,True,.115)
    # The audience behind sees a fitted fabric panel, with a narrow exposed structural rim.
    cushion(g,.675,.555,.052,(0,.389,.845),fabric,True,.115)
    rear=[(u,.414+v*.115,.845+v) for u,v in rounded(.648,.53,.11,3)]
    tube(g,rear+[rear[0]],.006,trim,5)
    for sx in (-.255,.255):
        tube(g,[(sx,.390,.675),(sx,.416,.91),(sx*.95,.433,1.015)],.0045,trim,5)
    # Piping occupies the lip of the cushion, following the same radiused silhouette.
    pts=[(u,.159+v*.115,.834+v) for u,v in rounded(.718,.635,.125,3)]
    tube(g,pts+[pts[0]],.008,trim,5)
    for side in (-1,1):
        x=side*.433
        tube(g,[(x,.24,.26),(x,.19,.66),(x,-.24,.65)],.036,shell,8)
        cushion(g,.115,.53,.081,(x,-.005,.686),shell,False)
        if room=='grand_format':
            ring(g,(x,-.16,.733),(.035,.035),trim,.007,12,'xy')
    if room=='deco_palace':
        for x in (-.18,0,.18):
            tube(g,[(x*.38,.18,.73),(x*.8,.19,.905),(x,.208,1.015)],.005,'bronze',5)
    return g.mesh()

def area_light(col,name,pt,target,color,power,size,size_y=None):
    light=bpy.data.lights.new(name,'AREA');light.energy=power;light.color=color
    light.shape='RECTANGLE';light.size=size;light.size_y=size_y or size
    o=obj(name,light,col);x,d,z=pt;o.location=(x,-d,z)
    x,d,z=target;o.rotation_euler=(Vector((x,-d,z))-o.location).to_track_quat('-Z','Y').to_euler()
    return o
