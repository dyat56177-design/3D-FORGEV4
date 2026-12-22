package app.forge3d.studio.gl

import android.opengl.GLES30

object Shaders {
    const val LIT_VS = """#version 300 es
layout(location=0) in vec3 aPos; layout(location=1) in vec3 aNrm; layout(location=2) in vec2 aUv;
uniform mat4 uVP; uniform mat4 uModel; uniform mat3 uNrmM; uniform float uOutline;
out vec3 vPos; out vec3 vNrm; out vec2 vUv;
void main(){ vec3 n=normalize(uNrmM*aNrm); vec4 w=uModel*vec4(aPos,1.0); w.xyz+=n*uOutline; vPos=w.xyz; vNrm=n; vUv=aUv; gl_Position=uVP*w; }"""

    const val LIT_FS = """#version 300 es
precision highp float;
in vec3 vPos; in vec3 vNrm; in vec2 vUv;
uniform vec3 uCam; uniform vec3 uColor; uniform float uMetal; uniform float uRough; uniform float uOpacity; uniform vec3 uEmit;
uniform int uClay; uniform int uHas; uniform mat3 uUvT; uniform vec3 uAmb;
uniform sampler2D uBase; uniform sampler2D uRoughT; uniform sampler2D uMetalT; uniform sampler2D uNormalT; uniform sampler2D uAoT;
uniform int uNL; uniform vec4 uLP[4]; uniform vec3 uLC[4]; uniform vec4 uLD[4]; uniform float uLR[4]; uniform float uSpec;
uniform highp sampler2DShadow uShadow; uniform mat4 uLightVP; uniform int uShadowOn; uniform int uShadowIdx;
out vec4 o;
float shadowAt(vec3 p, vec3 n, float nl){
  vec4 sp=uLightVP*vec4(p+n*0.02,1.0); vec3 c=sp.xyz/sp.w*0.5+0.5;
  if(c.x<0.0||c.x>1.0||c.y<0.0||c.y>1.0||c.z>1.0) return 1.0;
  float bias=0.0015+0.003*(1.0-nl); float s=0.0; vec2 ts=vec2(1.0/2048.0);
  for(int x=-1;x<=1;x++) for(int y=-1;y<=1;y++) s+=texture(uShadow,vec3(c.xy+vec2(float(x),float(y))*ts,c.z-bias));
  return s/9.0;
}
const float PI=3.14159265;
vec3 perturb(vec3 n, vec3 p, vec2 uv){
  vec3 dp1=dFdx(p), dp2=dFdy(p); vec2 du1=dFdx(uv), du2=dFdy(uv);
  vec3 d2=cross(dp2,n), d1=cross(n,dp1);
  vec3 T=d2*du1.x+d1*du2.x; vec3 B=d2*du1.y+d1*du2.y;
  float inv=inversesqrt(max(max(dot(T,T),dot(B,B)),1e-12));
  vec3 m=texture(uNormalT,vec2(uv.x,uv.y)).xyz*2.0-1.0;
  return normalize(mat3(T*inv,B*inv,n)*m);
}
void main(){
  vec3 N=normalize(vNrm); if(!gl_FrontFacing) N=-N;
  vec2 uv=(uUvT*vec3(vUv,1.0)).xy; uv.y=1.0-uv.y;
  vec3 base=uColor; float met=uMetal; float rou=uRough; float ao=1.0; float alpha=uOpacity;
  if(uClay==1){ base=vec3(0.36); met=0.0; rou=0.6; }
  else {
    if((uHas&1)!=0){ vec4 t=texture(uBase,uv); base*=pow(t.rgb,vec3(2.2)); alpha*=t.a; }
    if((uHas&2)!=0) rou*=texture(uRoughT,uv).g;
    if((uHas&4)!=0) met*=texture(uMetalT,uv).b;
    if((uHas&8)!=0) N=perturb(N,vPos,uv);
    if((uHas&16)!=0) ao=texture(uAoT,uv).r;
  }
  rou=clamp(rou,0.04,1.0);
  vec3 V=normalize(uCam-vPos); vec3 F0=mix(vec3(0.08*uSpec),base,met); vec3 diff=base*(1.0-met);
  vec3 col=uAmb*mix(0.55,1.0,N.y*0.5+0.5)*(diff+F0*0.3)*ao;
  for(int i=0;i<4;i++){
    if(i>=uNL) break;
    vec3 L; float att=1.0; float rl=rou;
    if(uLP[i].w<0.5){ L=normalize(-uLD[i].xyz); }
    else { vec3 d=uLP[i].xyz-vPos; float dist=length(d); L=d/max(dist,1e-4); float r=dist/max(uLR[i],0.1); att=clamp(1.0-r*r*r*r,0.0,1.0); att*=att/(dist*dist+1.0);
      if(uLP[i].w>1.5&&uLP[i].w<2.5){ float c=dot(-L,normalize(uLD[i].xyz)); att*=smoothstep(uLD[i].w,uLD[i].w+0.08,c); }
      if(uLP[i].w>2.5){ att*=0.5+0.5*max(dot(-L,normalize(uLD[i].xyz)),0.0); rl=clamp(rou+uLD[i].w/(dist+0.5),0.0,1.0); } }
    float NL=max(dot(N,L),0.0); vec3 H=normalize(V+L); float NH=max(dot(N,H),0.0); float NV=max(dot(N,V),0.001); float VH=max(dot(V,H),0.0);
    if(uShadowOn==1&&i==uShadowIdx) att*=shadowAt(vPos,N,NL);
    float a=rl*rl; float a2=a*a; float dd=NH*NH*(a2-1.0)+1.0; float D=a2/(PI*dd*dd);
    float k=(rl+1.0)*(rl+1.0)/8.0; float G=(NL/(NL*(1.0-k)+k))*(NV/(NV*(1.0-k)+k));
    vec3 F=F0+(1.0-F0)*pow(1.0-VH,5.0); vec3 spec=D*G*F/(4.0*NV*max(NL,0.001)+1e-4);
    col+=((1.0-F)*diff/PI+spec)*uLC[i]*att*NL;
  }
  col+=uEmit; col=pow(max(col,vec3(0.0)),vec3(1.0/2.2)); o=vec4(col,alpha);
}"""

    const val FLAT_VS = """#version 300 es
layout(location=0) in vec3 aPos; uniform mat4 uMVP; uniform float uPointSize; void main(){ gl_Position=uMVP*vec4(aPos,1.0); gl_PointSize=uPointSize; }"""
    const val FLAT_FS = """#version 300 es
precision mediump float; uniform vec4 uColor; out vec4 o; void main(){ o=uColor; }"""

    const val DEPTH_VS = """#version 300 es
layout(location=0) in vec3 aPos; uniform mat4 uLVP; uniform mat4 uModel; void main(){ gl_Position=uLVP*uModel*vec4(aPos,1.0); }"""
    const val DEPTH_FS = """#version 300 es
precision mediump float; void main(){}"""
    const val GROUND_VS = """#version 300 es
layout(location=0) in vec3 aPos; uniform mat4 uVP; out vec3 vPos; void main(){ vPos=aPos; gl_Position=uVP*vec4(aPos,1.0); }"""
    const val GROUND_FS = """#version 300 es
precision highp float; in vec3 vPos; uniform highp sampler2DShadow uShadow; uniform mat4 uLightVP; out vec4 o;
void main(){
  vec4 sp=uLightVP*vec4(vPos,1.0); vec3 c=sp.xyz/sp.w*0.5+0.5; float s=1.0;
  if(c.x>=0.0&&c.x<=1.0&&c.y>=0.0&&c.y<=1.0&&c.z<=1.0){ s=0.0; vec2 ts=vec2(1.0/2048.0);
    for(int x=-1;x<=1;x++) for(int y=-1;y<=1;y++) s+=texture(uShadow,vec3(c.xy+vec2(float(x),float(y))*ts,c.z-0.002)); s/=9.0; }
  float fade=1.0-smoothstep(12.0,20.0,length(vPos.xz)); o=vec4(0.0,0.0,0.0,(1.0-s)*0.5*fade);
}"""

    fun program(vs: String, fs: String): Int {
        fun compile(type: Int, src: String): Int {
            val s = GLES30.glCreateShader(type); GLES30.glShaderSource(s, src); GLES30.glCompileShader(s)
            val ok = IntArray(1); GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) { val log = GLES30.glGetShaderInfoLog(s); GLES30.glDeleteShader(s); throw RuntimeException("Shader compile failed: $log") }
            return s
        }
        val p = GLES30.glCreateProgram(); val v = compile(GLES30.GL_VERTEX_SHADER, vs); val f = compile(GLES30.GL_FRAGMENT_SHADER, fs)
        GLES30.glAttachShader(p, v); GLES30.glAttachShader(p, f); GLES30.glLinkProgram(p)
        val ok = IntArray(1); GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) throw RuntimeException("Program link failed: ${GLES30.glGetProgramInfoLog(p)}")
        GLES30.glDeleteShader(v); GLES30.glDeleteShader(f)
        return p
    }
}
