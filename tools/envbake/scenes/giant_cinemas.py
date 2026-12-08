"""Author a complete large-screen cinema in Blender.
blender -b -P tools/envbake/scenes/giant_cinemas.py -- ROOM /path/ROOM.blend
Every selectable seat is a real linked chair. Blender Y faces the screen, glTF -Z faces the screen.
"""
from pathlib import Path
import sys,csv,math,random
HERE=Path(__file__).resolve().parent
sys.path.insert(0,str(HERE))
from cinema_craft import *
import cinema_architecture as arch

class Auditorium:
    def __init__(self,id):
        self.id=id;self.groups={}
        with (HERE.parents[2]/'app/src/main/resources/cinema-layouts.csv').open() as stream:
            raw=next(r for r in csv.DictReader(stream) if r['id']==id)
        self.plan={k:float(v) for k,v in raw.items() if k!='id'}
        p=self.plan;self.width=p['width'];self.sh=self.width/p['aspect'];self.bottom=p['bottom']
        self.top=self.sh+self.bottom;self.centerZ=self.bottom+self.sh/2
        self.half=self.width*.5+(2.2 if id=='deco_palace' else 1.7)
        self.height=self.top+1.9
        self.first=p['nearDepth']+p['screenZ'];self.step=(p['standardDepth']-p['nearDepth'])/2
        self.rise=(p['standardFloor']-p['nearFloor'])/2;self.length=self.first+self.step*6.9
        self.collections={}
        for name in ('architecture','chairs','base','house','ambc','cameras'):
            c=bpy.data.collections.new(name);bpy.context.scene.collection.children.link(c);self.collections[name]=c
    def group(self,key):
        if key not in self.groups:self.groups[key]=Batch(key)
        return self.groups[key]
    def floor(self,d):
        return max(0,self.plan['nearFloor']+(d-self.first)*self.rise/self.step)
    def light(self,layer,p,target,color,power,size):
        return area_light(self.collections[layer],layer+' luminaire',p,target,color,power,size)
    def seats(self):
        g=self.group('riser_terraces');trim=self.group('detail_aisle nosings');chair=seat_mesh(self.id)
        n=12 if self.id=='grand_format' else 10
        pitch=self.plan['seatPitch'];W=self.half
        for r in range(7):
            d=self.first+r*self.step;z=self.floor(d);tread=self.step
            # A seat is inset from its front drop; the rear riser starts well behind its back.
            front=d-tread*.48
            aisles=[(-4*pitch,.96),(4*pitch,.96)]
            edges=[(-W+.05,-4*pitch-.49),(-4*pitch+.49,4*pitch-.49),(4*pitch+.49,W-.05)]
            mat='carpet'
            for left,right in edges:
                box(g,((left+right)*.5,front+tread/2,z/2-.02),(right-left,tread+.005,z+.04),mat)
            for ax,ww in aisles:
                prev=self.floor(d-self.step)
                for t in range(4):
                    h=prev+(z-prev)*(t+1)/4;dy=front+tread*(t+.5)/4
                    box(g,(ax,dy,h/2-.02),(ww,tread/4+.002,h+.04),mat)
                    box(trim,(ax,dy-tread/8+.024,h+.009),(ww-.12,.037,.016),'bronze')
                    for sign in (-1,1):
                        box(trim,(ax+sign*(ww*.5-.105),dy-tread/8+.02,h-.044),(.105,.044,.025),'warm guide')
            for col in range(-n,n+1):
                if abs(col)==4:continue
                x=col*pitch
                name=f'chair_r{r:02d}_c{col:+03d}'
                o=obj(name,chair,self.collections['chairs']);o.location=(x,-d,z);o.rotation_euler.z=math.atan2(x,d-self.plan['screenZ'])
                if r in (0,2,4) and col in (-2,0,2):
                    o['viewing_seat']={-7:'LEFT_WINDOW',-2:'LEFT',0:'CENTER',2:'RIGHT',7:'RIGHT_WINDOW'}[col]
                    o['viewing_distance']={0:'NEAR',2:'STANDARD',4:'FAR'}[r]
    def structure(self):
        W,L,H=self.half,self.length,self.height;g=self.group('shell_enclosure');f=self.group('detail_stage and exits')
        outer={'grand_format':'black masking','deco_palace':'iron'}[self.id]
        box(g,(0,L/2,-.16),(2*W+.46,L+2.7,.32),'granite')
        box(g,(0,-.58,H/2),(2*W+.30,.58,H+.4),outer)
        if self.id in ('grand_format','deco_palace'):
            box(g,(0,L+.16,H/2),(2*W+.35,.34,H+.25),outer)
            box(g,(0,L/2,H+.14),(2*W+.4,L+.5,.32),outer)
            for s in (-1,1):box(g,(s*(W+.11),L/2,H/2),(.28,L+.45,H+.25),outer)
        # Frame face at z(glTF)=0, behind film (0.04) and runtime black backing.
        box(f,(0,-.17,self.centerZ),(self.width+.55,.24,self.sh+.48),'black masking')
        box(f,(0,-.030,self.centerZ),(self.width,.038,self.sh),'screen')
        box(f,(0,.09,self.bottom-.34),(self.width+1.0,.90,.42),outer)

        for s in (-1,1):
            x=s*W*.65;d=L-.10;z=self.floor(self.first+6*self.step)
            box(f,(x,d,z+1.28),(1.80,.27,2.56),'iron')
            box(f,(x,d-.17,z+1.22),(1.51,.16,2.38),outer)
            for t in (-1,1):
                box(f,(x+t*.80,d-.28,z+1.24),(.06,.09,2.53),'bronze')
                box(f,(x+t*.19,d-.28,z+1.06),(.28,.08,.050),'brass')
            box(f,(x,d-.27,z+2.65),(.30,.10,.07),'warm guide')
    def lighting(self):
        # Exit/sky light remains when the house is dark. A separate white screen bounce is tinted by live playback.
        for j in range(3):
            d=3+(self.length-5)*j/2
            self.light('base',(0,d,self.height-.50),(0,d,self.floor(d)),(.41,.49,.64),240 if self.id=='grand_format' else 430,7)
        area_light(self.collections['ambc'],'screen bounce',(0,.09,self.centerZ),(0,self.length*.64,self.floor(self.length*.64)+.9),
                   (1,1,1),1350,self.width*.84,self.sh*.70)
        for j in range(2):
            d=5+self.length*.48*j
            self.light('house',(0,d,self.height-.73),(0,d,self.floor(d)),(1,.84,.70),1200 if self.id=='deco_palace' else 830,7)
        self.light('base',(0,self.length-.6,self.height*.72),(0,0,self.centerZ),(.78,.83,1),430,5)

def main():
    id,dest=sys.argv[sys.argv.index('--')+1:];bpy.ops.wm.read_factory_settings(use_empty=True)
    sc=bpy.context.scene;palette();a=Auditorium(id)
    sc.render.engine='CYCLES';sc.cycles.samples=24;sc.cycles.use_denoising=True
    sc.world=bpy.data.worlds.new('Night environment');sc.world.use_nodes=True
    bg=sc.world.node_tree.nodes['Background'];bg.inputs['Color'].default_value=(.12,.17,.26,1);bg.inputs['Strength'].default_value=.15
    a.structure();a.seats()
    {'grand_format':arch.grand,'deco_palace':arch.deco}[id](a)
    a.lighting()
    for key,g in a.groups.items():
        if g.verts:obj(key,g.mesh(),a.collections['architecture'])
    d=a.plan['screenZ']+a.plan['standardDepth'];z=a.plan['standardFloor']
    cam=obj('Standard seat',bpy.data.cameras.new('Standard seat camera'),a.collections['cameras'])
    cam.location=(0,-d,z+1.64);cam.rotation_euler=(Vector((0,0,a.centerZ))-cam.location).to_track_quat('-Z','Y').to_euler();cam.data.angle=math.radians(98);cam.data.clip_end=220
    sc.camera=cam;sc['seat']=[0,-d,z];sc['eye']=1.64;sc['screen']=[0,0,a.centerZ,a.width,a.sh]
    sc['cinema_id']=id;sc['film_tint']=(.6,.70,.85);sc['film_mean']=.17
    sc.render.resolution_x=1200;sc.render.resolution_y=750;sc.render.resolution_percentage=100
    sc.view_settings.view_transform='AgX'
    bpy.context.preferences.filepaths.save_version=0
    bpy.ops.wm.save_as_mainfile(filepath=str(Path(dest).resolve()),compress=True)
    print('Cinema model:',id,len(sc.objects),'objects',sum(len(g.faces) for g in a.groups.values()),'architecture faces')
if __name__=='__main__':main()
