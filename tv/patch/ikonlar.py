from PIL import Image, ImageDraw, ImageFont, ImageFilter
import sys, os
F=sys.argv[1]
OUT=sys.argv[2]
os.makedirs(OUT, exist_ok=True)
def font(sz,w="Black"):
    f=ImageFont.truetype(F,sz); f.set_variation_by_name(w); return f
def grad(w,h,c1,c2):
    im=Image.new("RGB",(w,h)); d=ImageDraw.Draw(im)
    for i in range(w+h):
        t=i/(w+h); c=tuple(int(c1[k]*(1-t)+c2[k]*t) for k in range(3))
        d.line([(i,0),(0,i)],fill=c,width=2)
    return im
def logo(S):
    g=grad(S,S,(255,63,164),(90,40,200)).convert("RGBA")
    m=Image.new("L",(S,S),0); ImageDraw.Draw(m).rounded_rectangle((0,0,S-1,S-1),radius=int(S*0.22),fill=255)
    im=Image.new("RGBA",(S,S),(0,0,0,0)); im.paste(g,(0,0),m)
    d=ImageDraw.Draw(im)
    # konuşma balonu
    x0,y0,x1,y1=S*0.17,S*0.2,S*0.83,S*0.68
    d.rounded_rectangle((x0,y0,x1,y1),radius=int(S*0.12),fill=(255,255,255,255))
    d.polygon([(S*0.3,y1-2),(S*0.27,S*0.82),(S*0.45,y1-2)],fill=(255,255,255,255))
    f=font(int(S*0.27)); t="TR"; w=d.textlength(t,font=f)
    d.text(((S-w)/2,S*0.255),t,font=f,fill=(200,30,120,255))
    # ses dalgası
    for i,h in enumerate([0.05,0.09,0.05]):
        cx=S*(0.66+i*0.06); d.rounded_rectangle((cx-S*0.012,S*0.86-S*h,cx+S*0.012,S*0.86+S*h),radius=4,fill=(255,255,255,230))
    return im
logo(512).save(os.path.join(OUT,"dmb_logo.png")); logo(192).save(os.path.join(OUT,"dmb_ikon.png"))
b=grad(320,180,(255,63,164),(60,30,150)).convert("RGBA"); d=ImageDraw.Draw(b)
l=logo(120); b.paste(l,(14,30),l)
d.text((146,48),"Dublaj",font=font(34),fill="white"); d.text((146,88),"Mı Bu?",font=font(34),fill="white")
d.text((148,134),"Türkçe altyazı",font=font(15,"SemiBold"),fill=(255,230,245))
b.convert("RGB").save(os.path.join(OUT,"dmb_banner.png"))
