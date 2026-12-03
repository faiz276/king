package com.fanclub.kinglive

/**
 * GLSL ES 1.00 sources. All scene geometry is expressed in *canvas* coordinates (0..1 of the art canvas,
 * y down) and mapped to the screen with uMap = (scaleX, scaleY, parallaxX, parallaxY):
 *   screenFrac = (canvas - 0.5) * scale + parallax + 0.5   (cover-fit + zoom + per-layer parallax)
 * Additive effects write alpha = 0 under blend (ONE, ONE_MINUS_SRC_ALPHA) => pure additive.
 */
object Shaders {
    private const val MAP = """
uniform vec4 uMap;
vec4 mapPos(vec2 c){ vec2 s=(c-0.5)*uMap.xy+uMap.zw; return vec4(s.x*2.0,-s.y*2.0,0.0,1.0); }
"""
    private const val PREC = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
"""
    private const val NOISE = """
float hash(vec2 p){ return fract(sin(dot(p,vec2(127.1,311.7)))*43758.5453); }
float vnoise(vec2 p){ vec2 i=floor(p), f=fract(p); f=f*f*(3.0-2.0*f);
  return mix(mix(hash(i),hash(i+vec2(1.0,0.0)),f.x), mix(hash(i+vec2(0.0,1.0)),hash(i+vec2(1.0,1.0)),f.x), f.y); }
float fbm(vec2 p){ float v=0.0, a=0.5; for(int i=0;i<4;i++){ v+=a*vnoise(p); p=p*2.03+vec2(17.0,9.0); a*=0.5; } return v; }
"""

    // ---------- textured quad (bg / subject / title / clock / glow) ----------
    const val QUAD_VS = """
attribute vec2 aCorner;
uniform vec4 uRect;
uniform vec4 uXf; // x = horizontal flip scale, y = rotation (rad), z = canvas aspect w/h
$MAP
varying vec2 vUv;
void main(){ vUv=aCorner;
  vec2 d=(aCorner-0.5)*uRect.zw; d.x*=uXf.x; d.y/=uXf.z;
  float c=cos(uXf.y), s=sin(uXf.y); d=vec2(c*d.x-s*d.y, s*d.x+c*d.y); d.y*=uXf.z;
  gl_Position=mapPos(uRect.xy+0.5*uRect.zw+d); }
"""
    const val QUAD_FS = """
precision mediump float;
uniform sampler2D uTex;
uniform vec4 uTint;      // rgb multiplier, a = alpha
uniform int uMode;       // 0 = normal (premultiplied texture), 1 = glow: tinted alpha, additive
uniform vec4 uWarpR;     // canvas rect of a local warp (z=0: none)
uniform vec4 uWarpP;     // xy = displacement (uv units), z = 0 gradient-down (cloth), 1 flat (rigid part)
uniform vec4 uWarpX;     // canvas rect kept rigid inside the warp (e.g. the gun in the hand); z=0: none
varying vec2 vUv;
void main(){
  vec2 uv=vUv;
  if(uWarpR.z>0.0){
    vec2 l=(vUv-uWarpR.xy)/uWarpR.zw;
    float ex=smoothstep(-0.25,0.15,l.x)*smoothstep(1.25,0.85,l.x);
    float ey=smoothstep(-0.25,0.15,l.y)*smoothstep(1.25,0.85,l.y);
    float w=uWarpP.z<0.5 ? pow(clamp(l.y,0.0,1.0),1.5)*ex*smoothstep(1.3,0.95,l.y) : ex*ey;
    if(uWarpX.z>0.0){ vec2 k=(vUv-uWarpX.xy)/uWarpX.zw;
      w*=1.0-smoothstep(-0.35,0.0,k.x)*smoothstep(1.35,1.0,k.x)*smoothstep(-0.35,0.0,k.y)*smoothstep(1.35,1.0,k.y); }
    uv-=uWarpP.xy*w;
  }
  vec4 t=texture2D(uTex,uv);
  if(uMode==1){ gl_FragColor=vec4(uTint.rgb*t.a*uTint.a,0.0); }
  else { gl_FragColor=vec4(t.rgb*uTint.rgb,t.a)*uTint.a; }
}
"""

    // ---------- procedural full-area effects ----------
    const val FX_VS = """
attribute vec2 aCorner;
uniform vec4 uRect;
$MAP
varying vec2 vC;
void main(){ vC=uRect.xy+aCorner*uRect.zw; gl_Position=mapPos(vC); }
"""
    const val FX_FS = """
$PREC
$NOISE
uniform int uMode;
uniform float uTime;
uniform float uAspect;   // canvas w/h
uniform vec4 uArea;      // canvas rect of the effect
uniform vec4 uColor;     // rgb + intensity
uniform vec4 uColor2;
uniform vec4 uP;         // mode params
uniform vec4 uQ;         // more params
uniform vec3 uColors[6];
uniform sampler2D uTex;  // bg (water) / lights layer
uniform sampler2D uTex2; // light ids
varying vec2 vC;
float edge(vec2 c, vec4 r, float f){ vec2 l=(c-r.xy)/r.zw; vec2 e=smoothstep(0.0,f,l)*smoothstep(0.0,f,1.0-l); return e.x*e.y; }
void main(){
  float t=uTime;
  vec2 cc=vec2(vC.x*uAspect,vC.y);  // isotropic canvas space
  if(uMode==1){ // smoke / fog : uP=(speed, scale, density, -)
    vec2 q=cc*uP.y+vec2(t*uP.x*0.06,-t*uP.x*0.04);
    float n=fbm(q+fbm(q*0.7+t*0.02*uP.x)*1.5);
    float a=smoothstep(0.35,0.95,n)*uP.z*uColor.a*edge(vC,uArea,0.25);
    gl_FragColor=vec4(mix(uColor.rgb,uColor2.rgb,n)*a,a);
  } else if(uMode==2){ // god rays : uP=(ox,oy,count,speed) uQ=(angle,spread,-,-)
    vec2 d=cc-vec2(uP.x*uAspect,uP.y); float r=length(d); float ang=atan(d.y,d.x);
    float rays=pow(0.5+0.5*sin(ang*uP.z+sin(t*uP.w+ang*3.0)*1.5),3.0);
    float m=smoothstep(uQ.y,0.0,abs(ang-uQ.x))*exp(-r*1.3)*smoothstep(0.0,0.12,r); // no round sun disc at origin
    gl_FragColor=vec4(uColor.rgb*rays*m*uColor.a*(1.0+uQ.z),0.0);
  } else if(uMode==3){ // disco cones : uP=(ox,oy,count,speed) uQ=(angle,spread,width,-)
    vec2 d=cc-vec2(uP.x*uAspect,uP.y); float r=length(d); float ang=atan(d.y,d.x);
    vec3 acc=vec3(0.0);
    for(int k=0;k<6;k++){ if(float(k)>=uP.z) break;
      float a0=uQ.x+sin(t*uP.w*0.7+float(k)*1.7)*uQ.y*1.6;
      float m=smoothstep(uQ.z,uQ.z*0.4,abs(ang-a0));
      acc+=uColors[k]*m*(0.6+0.4*sin(t*3.0+float(k)));
    }
    acc*=exp(-r*1.1)*(0.4+0.6*fbm(cc*6.0+t*0.3));
    gl_FragColor=vec4(acc*uColor.a,0.0);
  } else if(uMode==4){ // water shimmer + clouds over bg region : uP=(speed,scale,strength,clouds)
    vec2 l=(vC-uArea.xy)/uArea.zw;
    float n=fbm(vec2(l.x*uP.y*2.0,l.y*uP.y*6.0)+vec2(t*uP.x*0.15,t*uP.x*0.05));
    vec2 dist=vec2(sin(l.y*60.0+t*uP.x*2.0)*0.002,(n-0.5)*0.012)*uP.z;
    vec4 bg=texture2D(uTex,vC+dist);
    float sh=pow(max(0.0,vnoise(vec2(l.x*90.0,l.y*25.0)+vec2(t*uP.x,0.0))-0.55)*2.2,6.0);
    vec3 col=bg.rgb+uColor.rgb*sh*uColor.a;
    if(uP.w>0.5){ float cl=fbm(vec2(l.x*3.0-t*0.02*uP.x,l.y*2.0)*uP.y*0.5); col=mix(col,uColor2.rgb,smoothstep(0.55,0.85,cl)*0.5*uColor.a); }
    float a=edge(vC,uArea,0.12);
    gl_FragColor=vec4(col*a,a);
  } else if(uMode==5){ // flare : uP=(x,y,age,life)
    vec2 d=cc-vec2(uP.x*uAspect,uP.y); float k=1.0-clamp(uP.z/uP.w,0.0,1.0);
    float g=exp(-length(d)*14.0)+exp(-abs(d.y)*220.0)*exp(-abs(d.x)*5.0)*0.8+exp(-length(d)*3.0)*0.25;
    gl_FragColor=vec4(uColor.rgb*g*k*k*uColor.a*1.6,0.0);
  } else if(uMode==6){ // ripple rings : uP=(x,y,age,life)
    vec2 d=cc-vec2(uP.x*uAspect,uP.y); float r=length(d); float k=1.0-clamp(uP.z/uP.w,0.0,1.0);
    float R=uP.z*0.25; float ring=exp(-pow((r-R)*70.0,2.0))+0.5*exp(-pow((r-R*0.6)*90.0,2.0));
    gl_FragColor=vec4(uColor.rgb*ring*k*uColor.a,0.0);
  } else if(uMode==7){ // neon flicker glow in area : uP=(speed, flicker 0..1)
    vec2 l=(vC-uArea.xy)/uArea.zw*2.0-1.0; float g=exp(-dot(l,l)*2.2);
    float fl=1.0-uP.y*step(0.82,vnoise(vec2(t*uP.x*9.0,3.0)))-uP.y*0.5*step(0.9,vnoise(vec2(t*uP.x*23.0,7.0)));
    vec3 c=mix(uColor.rgb,uColor2.rgb,0.5+0.5*sin(t*uP.x*0.9));
    gl_FragColor=vec4(c*g*fl*uColor.a,0.0);
  } else if(uMode==8){ // light sweep band : uP=(speed,width) uQ.x=angle
    vec2 dir=vec2(cos(uQ.x),sin(uQ.x)); float s=dot(cc,dir);
    float c=mix(-0.4,1.4,fract(t*uP.x*0.08));
    float m=exp(-pow((s-c)/max(uP.y,0.01),2.0))*edge(vC,uArea,0.15);
    gl_FragColor=vec4(uColor.rgb*m*uColor.a,0.0);
  } else if(uMode==9){ // baked lights: uTex = additive light layer, uTex2 = id. uP=(mode,speed,minLevel,-) uQ.x=time since unlock
    vec3 L=texture2D(uTex,vC).rgb; float id=texture2D(uTex2,vC).r; float lv;
    if(uP.x<0.5){ // independent flicker: each light drifts on/off, rare stutters
      float h=fract(id*7.31+0.13);
      float n=vnoise(vec2(t*uP.y*(0.5+h)+h*40.0,h*17.0));
      lv=smoothstep(0.30,0.40,n)*(1.0-0.7*step(0.93,vnoise(vec2(t*uP.y*14.0+h*90.0,2.0))));
    } else { // sequence: lights come on one by one (by id), hold with flicker, go dark, repeat
      float c=mod(uQ.x*uP.y,7.0);
      float on=smoothstep(id*3.0,id*3.0+0.15,c);
      float fl=1.0-0.75*step(0.86,vnoise(vec2(t*10.0+id*30.0,5.0)));
      float off=1.0-smoothstep(6.0,6.5,c);
      lv=on*off*mix(1.0,fl,step(3.2,c));
    }
    lv=max(lv,uP.z);
    gl_FragColor=vec4(L*lv*uColor.a,0.0);
  } else { gl_FragColor=vec4(0.0); }
}
"""

    // ---------- GPU particles: static random seeds, motion computed in the vertex shader ----------
    const val PART_VS = """
attribute vec4 aSeed;
$MAP
uniform int uMode;
uniform float uTime, uSpeed, uSize, uAspect, uIntro, uBoost, uWind;
uniform vec4 uArea;
uniform vec4 uBurst;   // x,y,start,life
uniform vec3 uColor, uColor2;
varying vec4 vCol;
varying float vAng;
void main(){
  vAng=aSeed.w*6.28318+uTime*(aSeed.y-0.5)*3.0;
  vec2 p; float a=1.0; float sz=uSize; vec3 col=mix(uColor,uColor2,aSeed.y);
  if(uMode==1){ // embers
    float life=fract(uTime*uSpeed*0.12*(0.6+aSeed.y)+aSeed.x);
    p=vec2(uArea.x+aSeed.z*uArea.z+sin(uTime*(1.0+aSeed.w)+aSeed.x*40.0)*0.012, uArea.y+uArea.w-life*uArea.w);
    a=sin(life*3.14159)*(0.55+0.45*sin(uTime*(7.0+aSeed.w*9.0)+aSeed.x*50.0));
    sz*=0.5+aSeed.w;
  } else if(uMode==2){ // burst (sparks / card glints)
    float age=uTime-uBurst.z;
    float ang=aSeed.x*6.28318; float v=(0.15+aSeed.y)*uSpeed*0.35;
    p=uBurst.xy+vec2(cos(ang)/uAspect,sin(ang))*v*age*(1.0-0.35*age)+vec2(0.0,0.12*age*age);
    a=(age<0.0||age>uBurst.w)?0.0:pow(1.0-age/uBurst.w,1.5);
    sz*=0.5+aSeed.w;
  } else if(uMode==3){ // twinkle glints in area
    p=uArea.xy+aSeed.xy*uArea.zw;
    a=pow(max(0.0,sin(uTime*uSpeed*(0.5+aSeed.z)+aSeed.w*6.28318)),16.0);
    sz*=0.6+aSeed.z;
  } else if(uMode==5){ // falling: snow / rain / petals, wind-blown with gusts
    float life=fract(uTime*uSpeed*0.08*(0.7+aSeed.y*0.6)+aSeed.x);
    float gust=uWind*(1.0+0.5*sin(uTime*0.4+aSeed.z*2.0));
    p=vec2(uArea.x+fract(aSeed.z+life*gust)*uArea.z+sin(uTime*(0.8+aSeed.w)+aSeed.x*30.0)*0.008, uArea.y+life*uArea.w);
    a=smoothstep(0.0,0.06,life)*smoothstep(1.0,0.92,life);
    sz*=0.5+aSeed.w;
  } else if(uMode==6){ // dust motes drifting in area
    p=uArea.xy+aSeed.xy*uArea.zw+vec2(sin(uTime*0.3*uSpeed+aSeed.z*20.0),cos(uTime*0.23*uSpeed+aSeed.w*20.0))*0.02;
    a=0.3+0.7*pow(0.5+0.5*sin(uTime*(1.0+aSeed.z*2.0)+aSeed.w*6.0),3.0);
    sz*=0.4+aSeed.w;
  } else { // 4 bulbs: aSeed.xy = position, z = index 0..1
    p=aSeed.xy;
    float chase=0.6+0.4*step(0.5,fract(aSeed.z*4.0-uTime*uSpeed*0.5));
    float ign=smoothstep(aSeed.z*0.8,aSeed.z*0.8+0.08,uIntro);
    a=clamp(chase*ign+uBoost,0.0,1.6);
    col=mix(uColor2,uColor,ign);
  }
  vCol=vec4(col*a,a);
  gl_PointSize=sz;
  gl_Position=mapPos(p);
}
"""
    const val PART_FS = """
precision mediump float;
uniform int uShape; // 0 dot, 1 star, 2 bulb, 3 rain streak, 4 petal
uniform float uOpaque; // 0 = additive, 1 = covers what is behind (petals)
varying vec4 vCol;
varying float vAng;
void main(){
  vec2 p=gl_PointCoord-0.5; float d=length(p)*2.0; float m;
  if(uShape==3){ m=exp(-abs(p.x+p.y*0.15)*28.0)*smoothstep(0.5,0.15,abs(p.y))*0.8; gl_FragColor=vec4(vCol.rgb*m,0.0); return; }
  if(uShape==4){ float cs=cos(vAng), sn=sin(vAng); vec2 q=vec2(cs*p.x-sn*p.y, sn*p.x+cs*p.y);
    m=smoothstep(1.0,0.75,length(q*vec2(2.4,1.2))*2.0);
    gl_FragColor=vec4(vCol.rgb*m*(0.75+0.5*q.y), m*vCol.a*uOpaque); return; }
  if(uShape==1){ m=max(exp(-abs(p.x)*40.0)*exp(-abs(p.y)*5.0),exp(-abs(p.y)*40.0)*exp(-abs(p.x)*5.0))+exp(-d*5.0); }
  else if(uShape==2){ m=smoothstep(0.3,0.15,d)*1.5+exp(-d*3.5)*0.7; }
  else { m=pow(max(0.0,1.0-d),2.0); }
  gl_FragColor=vec4(vCol.rgb*m+vec3(m*m*0.25*vCol.a),0.0);
}
"""

    // ---------- lightning polyline ----------
    const val LINE_VS = """
attribute vec2 aPos;
$MAP
void main(){ gl_Position=mapPos(aPos); }
"""
    const val LINE_FS = """
precision mediump float;
uniform vec4 uColor;
void main(){ gl_FragColor=vec4(uColor.rgb*uColor.a,0.0); }
"""

    // ---------- final colour grade + vignette + flash (screen space) ----------
    const val GRADE_VS = """
attribute vec2 aCorner;
varying vec2 vUv;
void main(){ vUv=aCorner; gl_Position=vec4(aCorner*2.0-1.0,0.0,1.0); }
"""
    const val GRADE_FS = """
$PREC
uniform sampler2D uTex;
uniform vec3 uTint;
uniform vec4 uParams;  // exposure, contrast, saturation, vignette
uniform vec4 uFlash;   // rgb, amount
uniform float uScrAspect;
uniform float uGrain, uTime;
varying vec2 vUv;
void main(){
  vec3 c=texture2D(uTex,vUv).rgb*uParams.x*uTint;
  float l=dot(c,vec3(0.299,0.587,0.114));
  c=mix(vec3(l),c,uParams.z);
  c=(c-0.5)*uParams.y+0.5;
  vec2 d=(vUv-0.5)*vec2(uScrAspect,1.0)*1.6;
  c*=mix(1.0,smoothstep(1.0,0.25,length(d)),uParams.w);
  c+=uFlash.rgb*uFlash.a;
  c+=(fract(sin(dot(vUv*vec2(731.3,1371.7)+fract(uTime)*17.0,vec2(12.9898,78.233)))*43758.5453)-0.5)*uGrain;
  gl_FragColor=vec4(c,1.0);
}
"""
}
