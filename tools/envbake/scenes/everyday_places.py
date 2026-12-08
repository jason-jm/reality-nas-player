"""Two everyday places with a large video surface: Alpine lake house and harbour shipyard.
blender -b -P tools/envbake/scenes/everyday_places.py -- alpine_lake_house destination.blend
"""
import sys,csv,math,random
from pathlib import Path
HERE=Path(__file__).resolve().parent;ROOT=HERE.parents[2];sys.path.insert(0,str(HERE))
from cinema_craft import *
from giant_cinemas import Auditorium

def finishes():
    palette()
    for n,c,r,m,gr in [
        ('ash timber',(.52,.307,.157),.62,0,8),('limestone',(.58,.54,.43),.87,0,17),
        ('stone variation',(.44,.429,.365),.90,0,23),('mortar',(.30,.30,.27),.92,0,38),
        ('oatmeal linen',(.73,.64,.50),.82,0,132),('sage wool',(.25,.30,.22),.84,0,138),
        ('washed wool',(.59,.49,.38),.91,0,160),('concrete',(.215,.214,.187),.78,0,14),
        ('weathered wood',(.24,.195,.14),.82,0,9),('orange enamel',(.71,.225,.033),.51,.28,19),
        ('hull teal',(.014,.130,.139),.46,.26,15),('chalk paint',(.69,.66,.54),.62,.10,22),
        ('rust oxide',(.286,.090,.032),.80,.12,26),('rope',(.38,.273,.146),.93,0,65),
        ('quay rubber',(.039,.043,.045),.65,0,55),('shed zinc',(.26,.30,.31),.58,.47,20),
        ('wet quay',(.088,.103,.114),.50,.04,15),('tug windows',(.053,.147,.177),.21,.41,0),
        ('snow',(.85,.88,.91),.91,0,27),('pine',(.036,.116,.072),.85,0,37),
        ('lake water',(.082,.30,.34),.20,.37,15),('harbor water',(.057,.119,.168),.22,.46,33),
        ('terra cotta',(.39,.18,.105),.74,0,18)]:
        material(n,c,r,m,gr)
    material('rain film',(.038,.067,.087),.20,.38,grain=5)
    material('flame',(1,.35,.055),.40,emission=(.08,4))
    material('ember',(1,.64,.21),.35,emission=(.06,5))
    material('window glow',(.71,.51,.29),.36,emission=(.055,.68))

def slat(g,x,d,z,w,depth,height,mat,slots,axis='x'):
    for i in range(slots):
        t=(i+.5)/slots-.5
        if axis=='x': box(g,(x+w*t,d,z),(w/slots-.011,depth,height),mat)
        else: box(g,(x,d+depth*t,z),(w,depth/slots-.011,height),mat)

def beam(g,pt,end,w,h,mat):
    a,b=Vector(pt),Vector(end);axis=(b-a).normalized()
    u=axis.cross(Vector((0,0,1)))
    if u.length<.01:u=Vector((1,0,0))
    u.normalize();v=axis.cross(u).normalized()
    pts=[tuple(c+i*u*w/2+j*v*h/2) for c in (a,b) for j in(-1,1) for i in(-1,1)]
    g.part(pts,[(2,3,1,0),(4,5,7,6),(0,1,5,4),(1,3,7,5),(3,2,6,7),(2,0,4,6)],mat)

def stone_wall(g,axis,at,start,length,lo,height,seed):
    rng=random.Random(seed);courses=max(2,round(height/.48))
    for k in range(courses):
        run=0;h=height/courses
        while run<length-.028:
            w=min(length-run,rng.uniform(.47,1.15));depth=rng.uniform(.12,.20);m='limestone' if rng.random()>.23 else 'stone variation'
            if axis=='x':box(g,(start+run+w/2,at,lo+(k+.5)*h),(max(.025,w-.018),depth,h-.016),m)
            else:box(g,(at,start+run+w/2,lo+(k+.5)*h),(depth,max(.025,w-.018),h-.016),m)
            run+=w

def panel(g,w,h,z0,at=0):
    box(g,(0,at-.14,z0+h/2),(w+.29,.22,h+.22),'iron')
    box(g,(0,at-.015,z0+h/2),(w,.025,h),'screen')

def vessel(g,x,d,z,r,h,mat):
    rings=[(0,.60),(.08,.78),(.55,1),(.85,.7),(1,.57)];vs=[];fs=[];n=16
    for height,mult in rings:
        vs += [(x+r*mult*cos(i*2*pi/n),d+r*mult*sin(i*2*pi/n),z+height*h) for i in range(n)]
    for k in range(len(rings)-1):
        for i in range(n):
            j=(i+1)%n;fs.append((k*n+i,k*n+j,(k+1)*n+j,(k+1)*n+i))
    fs.append(tuple(range(n-1,-1,-1)));g.part(vs,fs,mat,True)
    ring(g,(x,d,z+h),(r*.59,r*.59),mat,.009,n,'xy')
def pine(g,x,d,z,h,rng):
    tube(g,[(x,d,z),(x+.07,d,z+h*.98)],.10*h,'bark',7,[.07*h,.015*h])
    for k in range(5):
        t=k/6;n=11;r=h*(.27-.18*t)
        coords=[(x,d,z+h*(.50+.124*k))]
        for j in range(n):
            ang=j*2*pi/n;rad=r*rng.uniform(.76,1.07)
            coords.append((x+rad*cos(ang),d+rad*sin(ang),z+h*(.16+.142*k)+rng.uniform(-.1,.1)*r))
        g.part(coords,[(0,j+1,1+(j+1)%n) for j in range(n)],'pine')
        if k>0:
            caps=[(x,d,z+h*(.50+.124*k)+.008)]+[(x+(cx-x)*.58,d+(cy-d)*.58,z+h*(.37+.135*k)) for cx,cy,_ in coords[1:]]
            g.part(caps,[(0,j+1,1+(j+1)%n) for j in range(n)],'snow')
def panorama(a,name,brightness):
    # Distant mountains/sky wrap behind independently modelled land, lake, watercraft and foreground objects.
    m=material('distant landscape',(.18,.22,.28),1,emission=(brightness,0))
    nt=m.node_tree;b=nt.nodes['Principled BSDF'];b.inputs['Base Color'].default_value=(.008,.012,.018,1)
    geo=nt.nodes.new('ShaderNodeNewGeometry');sub=nt.nodes.new('ShaderNodeVectorMath');sub.operation='SUBTRACT'
    sub.inputs[1].default_value=(0,-8,2.7)
    nt.links.new(geo.outputs['Position'],sub.inputs[0]);env=nt.nodes.new('ShaderNodeTexEnvironment')
    env.image=bpy.data.images.load(str(ROOT/'design/cinema-expansion'/name));env.image.pack()
    # Both approaches to the panoramic seam sample the same azimuth on the source photograph.
    xyz=nt.nodes.new('ShaderNodeSeparateXYZ');nt.links.new(sub.outputs[0],xyz.inputs[0])
    fold=nt.nodes.new('ShaderNodeMath');fold.operation='ABSOLUTE';nt.links.new(xyz.outputs['Y'],fold.inputs[0])
    direction=nt.nodes.new('ShaderNodeCombineXYZ')
    nt.links.new(xyz.outputs['X'],direction.inputs['X']);nt.links.new(fold.outputs[0],direction.inputs['Y'])
    nt.links.new(xyz.outputs['Z'],direction.inputs['Z']);nt.links.new(direction.outputs[0],env.inputs['Vector'])
    nt.links.new(env.outputs[0],b.inputs['Emission Color'])
    g=a.group('vista_horizon');rad=96
    for j in range(64):
        t=2*pi*j/64;u=2*pi*(j+1)/64
        for lo,hi in ((-50,4),(4,30),(30,80)):
            pts=[(rad*cos(t),8+rad*sin(t),lo),(rad*cos(u),8+rad*sin(u),lo),(rad*cos(u),8+rad*sin(u),hi),(rad*cos(t),8+rad*sin(t),hi)]
            g.part(pts,[(3,2,1,0)],m.name)
    g.part([(rad*cos(2*pi*j/64),8+rad*sin(2*pi*j/64),79.98) for j in range(64)],[tuple(reversed(range(64)))],m.name)

def table(g,x,d,z,w,h,mat='oiled oak'):
    box(g,(x,d,z+h),(w,w*.56,.10),mat)
    for i in (-1,1):
        for j in (-1,1):beam(g,(x+i*w*.39,d+j*w*.21,z),(x+i*w*.35,d+j*w*.18,z+h-.04),.066,.065,'iron')
def home_furniture(item,w):
    g=Batch(item);linen='cognac leather' if item in ('leather_chair','reading_chair') else 'oatmeal linen'
    if item=='ottoman':
        cushion(g,w,.82,.34,(0,-.01,.37),'washed wool',False)
        box(g,(0,0,.15),(w*.82,.60,.17),'oiled oak')
        return g
    long=item in ('sofa','settee','window_bench','daybed')
    depth=.84 if long else 1.02 if item=='chaise' else .74
    box(g,(0,0,.265),(w-.05,depth-.03,.16),'oiled oak')
    for side in (-1,1):
        for dw in(-1,1):tube(g,[(side*w*.40,dw*depth*.39,.015),(side*w*.36,dw*depth*.35,.26)],.039,'ipe',8)
    count=3 if w>2.1 else 2 if w>1.43 else 1
    for j in range(count):
        x=w*((j+.5)/count-.5)
        cushion(g,w/count-.018,depth*.9,.19,(x,-.01,.445),linen,False)
        if item not in ('daybed','window_bench'):
            cushion(g,w/count-.035,.54,.19,(x,.30,.718),linen,True,.22)
    if item in ('sofa','settee','leather_chair','reading_chair'):
        for s in(-1,1):cushion(g,.14,depth*.92,.26,(s*(w*.5-.025),.013,.59),linen,False)
    if item=='chaise':cushion(g,w*.91,.63,.14,(0,.36,.66),linen,True,.56)
    if item in ('sofa','daybed','window_bench'):
        cushion(g,.39,.32,.16,(w*.29,.14,.60),'sage wool',True,.20)
        # A woven throw across one end; the fringe falls off the seat toward the floor.
        g.part([(-w*.46,-.43,.55),(-w*.12,-.43,.55),(-w*.12,.19,.55),(-w*.46,.19,.55),
                (-w*.46,-.46,.29),(-w*.12,-.46,.29)],[(0,1,2,3),(1,0,4,5)],'washed wool')
        for k in range(12):
            x=-w*.46+w*.34*k/11;tube(g,[(x,-.46,.30),(x+.004,-.46,.25)],.0038,'washed wool',4)
    return g

def maritime_furniture(item,w):
    g=Batch(item)
    if item in ('work_stool','dock_stool'):
        tube(g,[(0,0,.045),(0,0,.48)],w*.34,'rope' if item=='dock_stool' else 'iron',14)
        tube(g,[(0,0,.42),(0,0,.50)],w*.49,'weathered wood',18)
        for zz in (.10,.17,.23,.30,.37):ring(g,(0,0,zz),(w*.35,w*.35),'bronze' if item=='work_stool' else 'rope',.014,18,'xy')
        return g
    if item in ('deck_chair','cafe_chair'):
        for sign in(-1,1):
            x=sign*w*.44
            for ya,yb in [(-.39,.30),(.38,-.27)]:
                beam(g,(x,ya,.02),(x,yb,.68),.054,.057,'oiled oak' if item=='deck_chair' else 'iron')
            beam(g,(x,.19,.33),(x,.47,.97),.052,.056,'oiled oak')
        for k in range(8):
            x=w*((k+.5)/8-.5)
            mat='chalk paint' if k%2 else 'hull teal'
            g.part([(x-w/16,-.32,.50),(x+w/16,-.32,.50),(x+w/16,.13,.41),(x-w/16,.13,.41),(x+w/16,.42,.90),(x-w/16,.42,.90)],[(0,1,2,3),(3,2,4,5)],mat)
        return g
    for s in(-1,1):
        for t in(-1,1):beam(g,(s*w*.36,t*.24,.015),(s*w*.32,t*.17,.43),.080,.087,'gunmetal')
    slat(g,0,0,.47,w,.54,.092,'weathered wood',4,'d')
    if item not in ('work_perch','beam_bench'):
        for s in(-1,1):beam(g,(s*w*.36,.18,.25),(s*w*.36,.30,.98),.064,.072,'iron')
        for k in range(3):
            box(g,(0,.24+.026*k,.67+.13*k),(w,.061,.10),'weathered wood')
    for s in(-1,1):
        for t in(-1,1):tube(g,[(s*w*.36,t*.17,.51),(s*w*.36,t*.17,.525)],.019,'gunmetal',6)
    return g

def alpine(a):
    W,L,eave,ridge=10.3,21.5,9.55,13.8
    g=a.group('shell_glulam and glass');s=a.group('stone_limestone and hearth');decor=a.group('furn_living room');ext=a.group('exterior_lakeshore')
    panorama(a,'alpine-vista.jpg',.92)
    box(g,(0,L*.48,.37),(W*2+.6,L+1.5,.88),'concrete')
    # The floor is a continuous residential level; no seat platforms or tier noses.
    for j in range(15):
        for k in range(9):
            w=2*W/9;dd=(L+1)/15;box(g,(-W+(k+.5)*w,(j+.5)*dd-.44,.803),(w-.009,dd-.009,.034),'limestone' if (k+2*j)%9==0 else 'concrete')
    box(g,(0,-.47,eave/2),(W*2+.2,.64,eave),'concrete')
    g.part([(-W,-.49,eave),(W,-.49,eave),(0,-.49,ridge)],[(0,1,2),(2,1,0)],'concrete')
    for side in (-1,1):
        stone_wall(s,'x',-.045,side*(a.width/2+.12) if side>0 else -W,W-a.width*.5-.12,.82,eave-.82,31+side)
        pts=[(0,-1.1,ridge),(side*(W+.68),-1.1,eave-.23),(side*(W+.68),L+1,eave-.23),(0,L+1,ridge)]
        g.part(pts,[(0,1,2,3),(3,2,1,0)],'ash timber')
        for k in range(30):
            frac=(k+.5)/30;xx=side*(W+.48)*frac;zz=ridge+(eave-ridge)*frac-.075
            beam(g,(xx,-1,zz),(xx,L+.9,zz),.045,.058,'ipe')
    for j in range(6):
        # The end truss bears behind the media wall, clear of its top image edge.
        d=-.64 if j==0 else j*L/5
        for side in(-1,1):
            beam(g,(side*(W-.16),d,.82),(side*(W-.16),d,eave),.26,.30,'ash timber')
            beam(g,(side*(W+.52),d,eave-.20),(0,d,ridge-.17),.33,.48,'ash timber')
            beam(g,(side*W,d,eave-1.40),(side*(W-2.6),d,eave+.67),.21,.24,'ash timber')
        beam(g,(-W,d,eave-.28),(W,d,eave-.28),.25,.33,'ash timber')
        beam(g,(0,d,eave-.30),(0,d,ridge-.30),.29,.32,'ash timber')
        for k in(-1,1):
            box(g,(k*.23,d+.20,eave-.25),(.38,.035,.58),'iron')
            for z in (-.16,.16):tube(g,[(k*.24,d+.21,eave-.25+z),(k*.24,d+.24,eave-.25+z)],.036,'gunmetal',8)
    # Full-height glazing and timber sills along the lake. Outdoor geometry remains visible through the clear openings.
    for j in range(12):
        d=j*L/11;box(g,(-W,d,(eave+.82)/2),(.12,.082,eave-.82),'iron')
    for z in (1.02,4.7,8.35):beam(g,(-W,0,z),(-W,L,z),.084,.09,'iron')
    for j in range(7):box(g,(-W+.14,j*3.15+1.5,.91),(.41,3.13,.16),'ash timber')
    # A stone chimney with a real recess directed into the living room.
    right=W-.1;d=6.46;z=1.31;wide=3.7
    box(g,(W+.20,L/2,eave/2),(.43,L+.35,eave),'limestone')
    for dd in (d-wide*.5-.31,d+wide*.5+.31):stone_wall(s,'d',right-.51,dd-.34,.70,.82,eave-.82,round(dd*23))
    stone_wall(s,'d',right-.51,d-wide*.5,wide,z+1.52,eave-z-1.52,217)
    box(s,(right-.44,d,z-.15),(1.08,wide+1.25,.42),'stone variation')
    box(s,(right-.03,d,z+.76),(.09,wide,1.51),'black masking')
    for k in range(8):
        zz=z+.15+k*.037;u=d+(k-3.5)*.32
        tube(decor,[(right-.74,u-.31,zz),(right-.32,u+.30,zz+.12)],.084,'bark',9)
        ellipsoid(decor,(right-.57,u,zz+.29),(.070,.085,.23+.08*(k%3)),'flame',9,6)
        ellipsoid(decor,(right-.64,u-.02,zz+.19),(.046,.065,.12),'ember',8,5)
    a.light('house',(right-.80,d,z+.65),(right-4.0,d,1.45),(1,.35,.095),310,1.4)
    rng=random.Random(80)
    for j in range(3):
        cy=11.7+j*2.5
        for k in range(5):box(decor,(W-.46,cy,1.1+k*.77),(.73,2.44,.078),'oiled oak')
        for k in range(4):
            yy=cy-1.02
            while yy<cy+.92:
                th=rng.uniform(.045,.135);h=rng.uniform(.23,.51)
                box(decor,(W-.52,yy,1.16+k*.77+h*.5),(.31,th,h),rng.choice(['ipe','deep enamel','terra cotta','sage wool','chalk paint']))
                yy+=th+.012
    # Rear kitchen, dining table and walkable mezzanine library.
    box(g,(0,L+.18,4.85),(2*W,.39,8.05),'limestone')
    box(g,(3.55,L-2.15,4.64),(12.4,4.55,.43),'ash timber')
    for xx in (-2.46,3.0,9.61):
        beam(g,(xx,L-4.3,.82),(xx,L-4.3,4.62),.22,.24,'ash timber')
    for k in range(20):
        x=-2.55+k*.643;beam(g,(x,L-4.40,4.85),(x,L-4.40,5.86),.035,.035,'iron')
    beam(g,(-2.55,L-4.4,5.85),(9.68,L-4.4,5.85),.074,.072,'oiled oak')
    for k in range(9):
        xx=-W+1.35+k*1.98
        box(decor,(xx,L-.82,1.35),(1.96,1.18,1.05),'oiled oak')
        box(decor,(xx,L-1.41,1.49),(.50,.050,.035),'iron')
    box(decor,(0,L-.83,1.92),(2*W-.55,1.43,.145),'stone variation')
    table(decor,-.8,L-5.5,.82,3.40,.82)
    for j in range(3):
        for sign in (-1,1):
            x=-1.94+j*1.15;d=L-5.50+sign*.78
            box(decor,(x,d,1.28),(.54,.53,.10),'ipe');box(decor,(x,d+sign*.23,1.56),(.55,.087,.55),'ipe')
            for sx in(-1,1):beam(decor,(x+sx*.20,d,.82),(x+sx*.18,d,1.25),.048,.055,'iron')
    # The living area sits on one woven rug; a low coffee table and a few books are off the sightline.
    box(decor,(.15,6.48,.837),(5.40,3.77,.029),'washed wool')
    for k in range(49):
        x=-2.52+k*.110;tube(decor,[(x,4.595,.851),(x,4.50,.837)],.009,'washed wool',5)
    table(decor,1.96,6.13,.85,1.42,.33);box(decor,(1.67,6.12,1.26),(.37,.25,.045),'deep enamel')
    vessel(decor,2.16,6.13,1.23,.092,.21,'terra cotta')
    for x,d,w in [(-5.9,7.85,.78),(4.93,8.27,.68)]:
        table(decor,x,d,.82,w,.44);vessel(decor,x,d,1.33,.059,.094,'chalk paint')
    for x,d in [(-5.85,10.0),(6.9,11.7)]:
        tube(decor,[(x,d,.83),(x,d,2.07)],.025,'bronze');vessel(decor,x,d,2.05,.20,.31,'cream opal')
        a.light('house',(x,d,2.16),(x+.30,d-1,1.05),(1,.70,.42),125,.43)
    panel(g,a.width,a.sh,a.bottom)
    # Shoreline is real geometry in front of the far mountains: snowy pines, rocks and water below the windows.
    box(ext,(-38,9,-.05),(55,90,.11),'lake water')
    for i in range(32):
        d=rng.uniform(-17,33);x=-W-rng.uniform(.8,5.4);r=rng.uniform(.15,1.0)
        ellipsoid(ext,(x,d,.12),(r*1.55,r,r*.6),'granite',10,5)
        ellipsoid(ext,(x,d,.26*r+.17),(r*1.37,r*.84,.24*r),'snow',10,4)
    for x,d,h in [(-14,-7,7),(-12,17,5.3),(-15,27,9),(-17,31,6),(-18,-13,8),(-22,29,10)]:pine(ext,x,d,.15,h,rng)
    for j in (2,9,16):
        a.light('base',(-W+1,j,6.8),(1,j+2,1.1),(.78,.88,1),1750,6)
    a.light('base',(0,14,8.5),(1,6,3),(1,.83,.64),620,7)
    for j in (4,12,18):a.light('house',(3,j,7.8),(1,j,.9),(1,.75,.47),560,3)

def coil(g,x,d,z,r,mat='rope',loops=4):
    p=[]
    for i in range(loops*28+1):
        t=i/28*2*pi;rr=r*(.30+.70*i/(loops*28));p.append((x+rr*cos(t),d+rr*.77*sin(t),z+.026+.012*sin(t*2)))
    tube(g,p,.028,mat,7)
def tug(g,x,d):
    # Five lofted hull cross-sections, with a curved bow and counter stern, not a rectangular hull.
    stations=[(-6.5,.15),(-5.8,1.10),(-4.3,1.91),(-2.0,2.30),(1.0,2.42),(3.6,2.32),(5.65,1.78),(6.15,.76)]
    vs=[];faces=[]
    for t,w in stations:
        edge=1.88+.26*max(-t/6.5,0)**2
        vs += [(x+xx*w,d+t,zz) for xx,zz in [(-.70,-.16),(-1,.76),(-.97,edge),(.97,edge),(1,.76),(.70,-.16)]]
    for j in range(len(stations)-1):
        for k in range(6):
            u=j*6+k;v=j*6+(k+1)%6;faces.append((u,v,v+6,u+6))
    faces += [tuple(reversed(range(6))),tuple(range(len(vs)-6,len(vs)))]
    g.part(vs,faces,'hull teal')
    for side in (-1,1):
        for z,mat in [(1.73,'chalk paint'),(1.01,'rust oxide')]:
            tube(g,[(x+side*w,d+t,z+.12*max(-t/6.5,0)**2) for t,w in stations],.074,mat)
        for t in (-4.2,-2.6,-.9,1.0,2.9,4.6):
            px=x+side*(1.98 if abs(t)>3.5 else 2.39)
            # Fenders are actual tubular tires hanging outside the hull.
            ring(g,(px,d+t,1.19),(.39,.42),'quay rubber',.12,18,'yz')
            for off in(-.14,.14):tube(g,[(px,d+t+off,1.60),(px-side*.19,d+t+off,1.92)],.025,'rope',6)
    box(g,(x,d+.50,2.54),(3.14,5.8,1.28),'chalk paint')
    box(g,(x,d-.37,3.50),(3.32,3.42,.67),'chalk paint')
    for side in (-1,1):
        for j in range(4):box(g,(x+side*1.67,d-1.65+j*.83,3.52),(.052,.65,.46),'tug windows')
        for j in range(4):
            ring(g,(x+side*1.59,d-1.68+j*1.08,2.68),(.18,.19),'bronze',.04,16,'yz')
    for j in range(4):box(g,(x-1.24+j*.82,d-2.10,3.52),(.62,.05,.46),'tug windows')
    box(g,(x,d-.32,3.92),(3.75,3.83,.17),'deep enamel')
    tube(g,[(x-.62,d+2.50,3.08),(x-.62,d+2.55,4.55)],.38,'hull teal',16)
    tube(g,[(x-.62,d+2.55,4.32),(x-.62,d+2.57,4.66)],.40,'quay rubber',16)
    tube(g,[(x,d-.45,4.02),(x+.06,d-.45,7.27)],.068,'chalk paint',9,[.095,.039])
    for zz,ww in [(5.3,1.9),(6.3,1.23),(7.10,.70)]:
        tube(g,[(x-ww/2,d-.45,zz),(x+ww/2,d-.45,zz)],.045,'gunmetal')
        ellipsoid(g,(x+ww/2,d-.45,zz+.07),(.08,.08,.095),'cream opal',8,5)
    for side in(-1,1):
        for j in range(6):
            y=d-4.5+j*1.64;tube(g,[(x+side*1.8,y,1.92),(x+side*1.8,y,2.63)],.029,'iron')
        beam(g,(x+side*1.8,d-4.50,2.63),(x+side*1.8,d+3.70,2.63),.052,.05,'chalk paint')
def harbor(a):
    panorama(a,'harbor-vista.jpg',.70);rng=random.Random(3412)
    dock=a.group('shell_quay and dock');fac=a.group('detail_shed facade');plant=a.group('detail_gantry and workshop')
    marine=a.group('exterior_vessels and breakwater');props=a.group('furn_boatyard fittings');sea=a.group('exterior_harbor water')
    # Waterside is a lower floating pontoon. The building and furniture sit at the measured deck heights.
    box(sea,(-19,12,-.12),(138,160,.22),'harbor water')
    for i in range(590):
        x=rng.uniform(-52,-10.2);d=rng.uniform(-31,62);l=rng.uniform(.15,1.16)
        tube(sea,[(x,d,.017),(x+l*.38,d+.04,.030),(x+l,d-.004,.016)],.014,'lake water',4)
    for j in range(15):
        for k in range(6):
            x=-5.48+(k+.5)*3.18;d=-.6+(j+.5)*2.0
            box(dock,(x,d,1.055),(3.17,1.99,1.99),'wet quay' if (j+k)%5 else 'concrete')
    for j in range(13):
        d=1+j*1.87
        box(dock,(-7.86,d,1.21),(4.77,1.855,.25),'ipe')
        slat(dock,-7.86,d,1.365,4.77,1.86,.09,'weathered wood',13,'d')
        for side in(-1,1):
            tube(props,[(-7.86+side*2.12,d,.07),(-7.86+side*2.12,d,1.72)],.115,'weathered wood',10)
        if j%3==0:
            coil(props,-9.30,d,1.42,.53)
            ring(props,(-10.28,d,1.02),(.39,.39),'quay rubber',.10,20,'yz')
    # Worn quay edge, drains and irregular rain patches register the ground plane beside the boat.
    for j in range(30):
        d=.2+j*.92
        box(props,(-5.19,d,2.054),(.13,.65,.008),'orange enamel')
        if j%3==0:
            box(props,(-3.83,d,2.058),(.32,.62,.015),'iron')
            for k in range(6):box(props,(-3.83,d-.25+k*.098,2.068),(.25,.035,.014),'gunmetal')
    for j in range(25):
        x=rng.uniform(-4.5,11.5);d=rng.uniform(.6,26);r=rng.uniform(.24,1.3)
        points=[(x,d,2.061)]
        for k in range(17):
            ang=2*pi*k/17;rad=r*rng.uniform(.65,1.07)
            points.append((x+cos(ang)*rad,d+sin(ang)*rad*.49,2.061))
        props.part(points,[(0,1+k,1+(k+1)%17) for k in range(17)],'rain film')
    # Small ramp bridges the public quay and the floating pontoon near the rear approach.
    for j in range(9):
        u=j/8;x=-5.24-u*1.88
        box(props,(x,16.7,2.04-u*.62),(.25,1.5,.104),'shed zinc')
    for side in(-1,1):
        y=16.7+side*.71;beam(props,(-5.22,y,2.98),(-7.10,y,2.36),.05,.06,'gunmetal')
    for j in range(7):
        d=1.9+j*3.80;x=-5.06;z=2.05
        box(props,(x,d,z+.04),(.52,.60,.08),'rust oxide')
        tube(props,[(x,d,z+.08),(x,d,z+.52)],.15,'gunmetal',12);tube(props,[(x,d,z+.45),(x,d,z+.56)],.23,'gunmetal',12)
        if j%2==0:coil(props,x+.64,d+.18,z+.015,.53)
    # Corrugated boat shed and the closed door that holds the large outdoor display.
    W=14.1;h=16.6;box(fac,(0,-.56,h*.5),(W*2,1.02,h),'shed zinc')
    for j in range(172):
        x=-W+(j+.5)*2*W/172;box(fac,(x,-.045,h*.5),(.043,.068,h),'gunmetal' if j%7 else 'rust oxide')
    for sign in(-1,1):
        beam(fac,(sign*W,-.12,h),(0,-.12,h+2.6),.20,.23,'gunmetal')
    fac.part([(-W,-.42,h),(W,-.42,h),(0,-.42,h+2.6)],[(0,1,2),(2,1,0)],'shed zinc')
    for k in range(24):
        x=-W+1.24+k*(2*W-2.48)/23
        box(fac,(x,.075,15.07),(.91,.12,.92),'window glow' if k%4 else 'tug windows')
    panel(fac,a.width,a.sh,a.bottom)
    for x in(-11.0,-4.0,4.0,11.0):
        beam(fac,(x,.14,14.0),(x,.95,14.35),.072,.085,'iron')
        ellipsoid(fac,(x,.98,14.25),(.24,.25,.16),'white practical',12,5)
        a.light('house',(x,1.02,14.18),(x,.23,10.8),(1,.65,.34),420,1.8)
    # The crane works over the repair bay on the right, with its lifted hook clear of the display.
    for x in (12.45,17.60):
        for d in (2.30,17.7):
            box(plant,(x,d,2.20),(.94,1.47,.29),'gunmetal')
            beam(plant,(x,d,2.28),(x,d,14.85),.57,.58,'orange enamel')
            for s in(-1,1):beam(plant,(x,d+s*.98,2.28),(x,d,4.9),.17,.18,'orange enamel')
        beam(plant,(x,1,15.05),(x,19.0,15.05),.45,.92,'orange enamel')
    for d in(2.30,17.7,7.60):
        beam(plant,(12.15,d,15.43),(17.94,d,15.43),.46,.78,'orange enamel')
    box(plant,(13.5,7.60,15.0),(1.22,1.34,.65),'gunmetal')
    for x in(13.32,13.64):tube(plant,[(x,7.6,14.8),(x,7.6,6.67)],.033,'iron')
    tube(plant,[(13.48,7.60,6.73),(13.48,7.60,6.31),(13.70,7.60,6.12),(13.91,7.60,6.25),(13.9,7.60,6.48)],.094,'orange enamel')
    for z in range(3,15):
        beam(plant,(12.12,2.18,z),(12.12,2.71,z),.045,.047,'chalk paint')
    for y in(2.15,2.75):beam(plant,(12.12,y,2.6),(12.12,y,14.62),.055,.063,'iron')
    box(plant,(13.57,12.7,3.96),(2.80,16.95,3.86),'shed zinc')
    box(plant,(13.32,12.7,5.99),(3.52,17.42,.18),'rust oxide')
    for k in range(13):
        d=5.1+k*1.23;box(plant,(12.13,d,4.54),(.11,.99,1.25),'window glow' if k%3 else 'tug windows')
        box(plant,(12.045,d,4.55),(.065,1.03,.048),'iron')
    for d in(7.2,12.6,18.3):
        box(props,(11.75,d,2.73),(.64,1.53,1.36),'rust oxide')
        for k in range(5):box(props,(11.39,d,2.30+k*.21),(.048,1.24,.04),'gunmetal')
        coil(props,10.98,d-1.0,2.06,.50)
    tug(marine,-14.0,8.05)
    for begin,end in [((-12.5,3.3,1.9),(-9.4,2.2,1.55)),((-12.15,13.,1.88),(-9.55,15.1,1.54))]:
        mid=tuple((u+v)/2 for u,v in zip(begin,end));tube(marine,[begin,(mid[0],mid[1],mid[2]-.38),end],.039,'rope',7)
    # Remote breakwater beacon has physical parallax when looking across the water.
    tube(marine,[(-35.0,-13.1,-.3),(-35.0,-13.1,6.52)],.78,'chalk paint',14,[.95,.58])
    tube(marine,[(-35.,-13.1,4.5),(-35.,-13.1,5.40)],.69,'rust oxide',14)
    tube(marine,[(-35.,-13.1,6.55),(-35.,-13.1,7.28)],.48,'cream opal',12)
    tube(marine,[(-35.,-13.1,7.29),(-35.,-13.1,7.75)],.66,'rust oxide',14,[.7,.075])
    for j in range(18):
        x=-35+j*1.2;d=-13+j*.30;ellipsoid(marine,(x,d,-.05),(.96,.65,.5),'granite',9,4)
    for x,d in [(-12.1,1.8),(-12.0,16.2),(12.20,16.5),(12.20,5.5)]:
        if x<0:
            for dx,dy in ((-.28,-.24),(.28,-.24),(0,.31)):
                tube(props,[(x+dx*1.29,d+dy*1.29,-.36),(x+dx,d+dy,1.97)],.135,'weathered wood',10)
            box(props,(x,d,2.0),(.98,.92,.14),'ipe')
        tube(props,[(x,d,2.05),(x,d,6.45)],.061,'gunmetal');beam(props,(x,d,6.43),(x-.65,d,6.47),.064,.064,'gunmetal')
        ellipsoid(props,(x-.63,d,6.43),(.225,.22,.11),'cream opal',12,5)
        a.light('house',(x-.63,d,6.34),(x-.7,d,2.05),(1,.60,.27),600,1.28)
    for d in(0,11,22):
        a.light('base',(-7,d,15),(0,d,1),(.51,.68,1.0),1250,10)
    a.light('base',(6,17,15),(0,3,4),(.98,.67,.43),900,10)

def main():
    id,dest=sys.argv[sys.argv.index('--')+1:];bpy.ops.wm.read_factory_settings(use_empty=True)
    finishes();a=Auditorium(id);sc=bpy.context.scene
    sc.render.engine='CYCLES';sc.world=bpy.data.worlds.new('Outdoor exposure');sc.world.use_nodes=True
    bg=sc.world.node_tree.nodes['Background'];bg.inputs[0].default_value=(.36,.47,.62,1);bg.inputs[1].default_value=.23
    (alpine if id=='alpine_lake_house' else harbor)(a)
    with (ROOT/'app/src/main/resources/cinema-places.csv').open() as f:places=[r for r in csv.DictReader(f) if r['room']==id]
    for loc in places:
        seat=loc['seat'];distance=loc['distance'];x,d,z,w=[float(loc[k]) for k in ('x','depth','floor','width')]
        data=(home_furniture if id=='alpine_lake_house' else maritime_furniture)(loc['item'],w)
        ob=obj(f"furn_{loc['item']}_{distance}_{seat}",data.mesh(),a.collections['chairs'])
        ob.location=(x,-(d+a.plan['screenZ']),z);ob.rotation_euler.z=math.atan2(x,d)
        ob['viewing_seat']=seat;ob['viewing_distance']=distance
    for name,g in a.groups.items():
        if g.verts:obj(name,g.mesh(),a.collections['architecture'])
    area_light(a.collections['ambc'],'screen bounce',(0,.14,a.centerZ),(0,9,1.9),(1,1,1),1250,a.width*.82,a.sh*.67)
    ctr=next(r for r in places if r['seat']=='CENTER' and r['distance']=='STANDARD')
    x,d,z=[float(ctr[k]) for k in ('x','depth','floor')];d+=a.plan['screenZ']
    cam=obj('Living viewpoint',bpy.data.cameras.new('Seated camera'),a.collections['cameras'])
    cam.location=(x,-d,z+1.64);cam.rotation_euler=(Vector((0,0,a.centerZ))-cam.location).to_track_quat('-Z','Y').to_euler()
    cam.data.clip_end=280;cam.data.angle=math.radians(97)
    sc.camera=cam;sc['seat']=[x,-d,z];sc['eye']=1.64;sc['screen']=[0,0,a.centerZ,a.width,a.sh];sc['cinema_id']=id;sc['film_mean']=.15
    sc.cycles.samples=32;sc.cycles.use_denoising=True;sc.view_settings.view_transform='AgX'
    bpy.context.preferences.filepaths.save_version=0;bpy.ops.wm.save_as_mainfile(filepath=str(Path(dest).resolve()),compress=True)
    print(id,len(places),'individual viewing positions',len(sc.objects),'objects')
if __name__=='__main__':main()
