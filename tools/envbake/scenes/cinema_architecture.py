"""Architectural details unique to each auditorium. Built as real geometry in Blender."""
from cinema_craft import *
import random

def grand(a):
    g=a.group('shell_acoustic baffles');f=a.group('detail_reveals');W,L,H=a.half,a.length,a.height
    for side in (-1,1):
        for j in range(6):
            d=(j+.5)*L/6
            for k in range(5):
                z=(k+.5)*H/5
                x=side*(W-.17-.07*((j+k)%2))
                box(g,(x,d,z),(.19,L/6-.07,H/5-.045),'charcoal felt')
            # A dark slot and reflected sheen between splayed panel leaves.
            tube(f,[(side*(W-.29),d-L/12+.03,.2),(side*(W-.30),d-L/12+.31,H-.3)],.036,'iron',6)
        for k in range(4):
            z=H*(.18+.19*k)
            tube(f,[(side*(W-.31),.2,z),(side*(W-.31),L-.2,z)],.018,'iron',6)
    for j in range(7):
        d=(j+.5)*L/7
        for k in range(7):
            x=(k-3)*W*.28
            box(g,(x,d,H-.10-.035*abs(k-3)),(W*.275,L/7-.10,.22),'charcoal felt')
        for x in (-W*.72,-W*.26,W*.26,W*.72):
            box(f,(x,d,H-.25),(1.10,.24,.055),'iron')
            box(f,(x,d,H-.285),(.80,.095,.032),'white practical')
        for s in (-1,1):
            a.light('house',(s*(W-.85),d,H-.54),(s*(W-.24),d,H*.48),(.94,.76,.60),680,1.25)
    for side in (-1,1):
        box(f,(side*(a.width/2+.24),-.03,a.centerZ),(.29,.50,a.sh+.7),'black masking')
    box(f,(0,-.02,a.top+.26),(a.width+.6,.65,.38),'black masking')
    for x in (-W*.22,0,W*.22):
        box(f,(x,L-.26,H*.79),(2.15,.17,1.10),'iron')
        box(f,(x,L-.38,H*.79),(1.87,.09,.82),'projector glass')
        for sign in (-1,1):box(f,(x+sign*.93,L-.46,H*.79),(.05,.10,.87),'gunmetal')

def deco(a):
    shell=a.group('shell_lacquer and velvet');g=a.group('detail_brass fans');l=a.group('detail_luminaires')
    W,L,H=a.half,a.length,a.height
    # Four nested returns form the proscenium; the brass lip never cuts into the active image.
    for i in range(4):
        off=.26+i*.23; x=a.width/2+off; top=a.top+off; d=-.08+i*.065
        for sign in (-1,1):
            box(g,(sign*x,d,(a.bottom+top)/2),(.15,.31,top-a.bottom),'brass' if i%2==0 else 'bronze')
        box(g,(0,d,top),(2*x+.14,.32,.15),'brass' if i%2==0 else 'bronze')
    for sign in (-1,1):
        for j in range(14):
            x=sign*(a.width/2+.91+.072*j)
            tube(shell,[(x,.08+.075*cos(j*1.8),a.bottom-.04),(x,.15*cos(j*1.8),a.top+.40)],.10,'burgundy',9)
    for side in (-1,1):
        for j in range(5):
            pitch=L/5;d=(j+.5)*pitch; foot=max(1.0,a.floor(d)-.25);crown=H-1.25
            box(shell,(side*(W-.12),d,(foot+crown)/2),(.28,pitch-.22,crown-foot),'burgundy')
            x=side*(W-.32);r=pitch*.408; lo=foot+1.04; hi=crown-.55
            for u in (d-r,d+r):tube(g,[(x,u,lo),(x,u,hi)],.035,'brass')
            for z in (lo,hi):tube(g,[(x,d-r,z),(x,d+r,z)],.035,'brass')
            # A chased sunburst in a shell-shaped stepped fan, rooted in a compact golden palmette.
            for k in range(-5,6):
                t=k/5;endz=hi-.55-abs(t)**1.6*(hi-lo)*.34
                tube(g,[(x-side*.03,d,lo+.32),(x-side*.04,d+t*r*.35,lo+(hi-lo)*.39),(x-side*.04,d+t*r*.95,endz)],.033 if k%2 else .046,'brass',7)
            for lift in (.0,.17,.31):
                path=[]
                for k in range(25):
                    t=-1+2*k/24
                    path.append((x-side*.04,d+r*t*.98,hi-.53-abs(t)**1.65*(hi-lo)*.34-lift))
                tube(g,path,.026,'brass')
            for k in range(-3,4):
                end=(x-side*.07,d+k*r*.095,lo+.74+(.3-.07*abs(k))*(hi-lo))
                tube(g,[(x-side*.08,d,lo+.14),end],.041,'bronze',6)
            at=d-pitch*.50+.09
            box(shell,(side*(W-.35),at,(foot+crown)/2),(.49,.38,crown-foot),'black masking')
            for k in range(-2,3):tube(g,[(side*(W-.60),at+k*.07,foot),(side*(W-.60),at+k*.07,crown)],.028,'bronze')
            for z in (foot+.25,crown-.20):box(g,(side*(W-.42),at,z),(.59,.65,.22),'brass')
            z=foot+(crown-foot)*.52
            for k in range(-2,3):
                tube(l,[(side*(W-.70),at+k*.078,z-.69+.08*abs(k)),(side*(W-.70),at+k*.078,z+.69-.08*abs(k))],.057,'cream opal')
            for off in (-.41,.41):box(l,(side*(W-.70),at,z+off),(.16,.48,.048),'brass')
            a.light('house',(side*(W-.96),at,z),(side*(W-4),d,z-.8),(1,.55,.27),670,1.3)
    # Coffered ceiling and octagonal chandeliers, with actual glass rods and open interiors.
    for j in range(4):
        d=(j+.5)*L/4
        for k in range(3):
            x=(k-1)*W*.62;ww=W*.60;dd=L/4-.38
            box(shell,(x,d,H-.13),(ww,dd,.29),'iron')
            for u in (-1,1):
                box(g,(x+u*ww*.49,d,H-.27),(.08,dd,.13),'brass')
                box(g,(x,d+u*dd*.48,H-.27),(ww,.08,.13),'bronze')
            for h in range(-3,4):box(g,(x+h*ww*.10,d,H-.30),(.055,dd*.82,.085),'bronze')
        if j<1:continue
        length=.9 if j==1 else .73
        tube(l,[(0,d,H),(0,d,H-length)],.062,'brass')
        for k,r in enumerate((1.42,1.02,.68,.37)):
            z=H-length-k*.29
            for h in (0,-.35):ring(l,(0,d,z+h),(r,r),'brass',.044,8,'xy')
            for n in range(8):
                aa=n*pi/4;bb=(n+1)*pi/4
                for t in (.10,.30,.50,.70,.90):
                    x=r*((1-t)*cos(aa)+t*cos(bb));y=d+r*((1-t)*sin(aa)+t*sin(bb))
                    tube(l,[(x,y,z-.34),(x,y,z-.009)],.034,'cream opal',7)
        a.light('house',(0,d,H-2.25),(0,d,a.floor(d)),(1,.72,.40),1650,3)
    for h in (.4,.7):
        box(g,(0,.10,a.bottom-h),(a.width+.6,.28,.08),'bronze')
