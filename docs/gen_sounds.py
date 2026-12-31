"""Tao tieng on lap lien mach. Tin hieu tuan hoan nen diem noi khong bi ngat."""
import numpy as np, subprocess, os
SR=44100
def noise(rng,n,shape):
    f=np.fft.rfftfreq(n,1/SR); s=shape(np.maximum(f,1e-9))*np.exp(2j*np.pi*rng.random(len(f))); s[f<20]=0; s[-1]=0
    x=np.fft.irfft(s,n); return x/x.std()
bp=lambda f,a,b:1/np.sqrt((1+(a/f)**4)*(1+(f/b)**4))
def slow(rng,n,maxf,lo,hi):
    t=np.arange(n)/n; T=n/SR; K=max(2,int(maxf*T)); y=sum(rng.normal()*np.sin(2*np.pi*(k*t+rng.random())) for k in range(1,K+1))
    y=(y-y.min())/(y.max()-y.min()); return lo+(hi-lo)*y
def drops(rng,n,count):
    y=np.zeros(n)
    for _ in range(count):
        L=int(SR*rng.uniform(.004,.018)); t=np.arange(L)/SR
        g=np.sin(2*np.pi*rng.uniform(1200,5500)*t)*np.exp(-t*rng.uniform(250,700))*np.minimum(1,t*4000)*rng.pareto(3)
        y[(rng.integers(n)+np.arange(L))%n]+=g
    return y/y.std()
def make(name,seed,secs,fn):
    n=SR*secs; common=np.random.default_rng(seed)
    env=fn('env',common,n); ch=[fn('ch',np.random.default_rng(seed*100+c),n)*env for c in(1,2)]
    x=np.stack(ch,1); x*=10**(-23/20)/x.std(); pk=np.abs(x).max()
    if pk>.89: x=np.tanh(x/.89)*.89
    p=(x*32767).astype('<i2').tobytes()
    subprocess.run(['ffmpeg','-y','-loglevel','error','-f','s16le','-ar',str(SR),'-ac','2','-i','-','-c:a','libvorbis','-q:a','3',f'sounds/{name}.ogg'],input=p,check=True)
flat=lambda k:(lambda f:1/f**k)
S={
 'white_noise':(1,30,lambda m,r,n:1 if m=='env' else noise(r,n,lambda f:bp(f,30,14000))),
 'pink_noise':(2,30,lambda m,r,n:1 if m=='env' else noise(r,n,flat(.5))),
 'brown_noise':(3,30,lambda m,r,n:1 if m=='env' else noise(r,n,lambda f:bp(f,45,20000)/f)),
 'rain':(4,40,lambda m,r,n:slow(r,n,.25,.85,1) if m=='env' else noise(r,n,lambda f:bp(f,500,9000)/f**.35)+.45*drops(r,n,9000)),
 'ocean':(5,60,lambda m,r,n:(.22+.78*np.clip(.5-.5*np.cos(2*np.pi*(6*np.arange(n)/n+.12*np.sin(2*np.pi*np.arange(n)/n))),0,1)**1.8) if m=='env' else noise(r,n,lambda f:bp(f,70,3500)/f**.6)),
 'wind':(6,60,lambda m,r,n:slow(r,n,.2,.3,1) if m=='env' else noise(r,n,lambda f:bp(f,90,700)/f**.4)),
 'fan':(7,30,lambda m,r,n:1 if m=='env' else noise(r,n,lambda f:bp(f,80,1400)/f**.5)+.12*np.sin(2*np.pi*120*np.arange(n)/SR)),
}
if __name__=='__main__':
    os.makedirs('sounds',exist_ok=True)
    for k,(seed,secs,fn) in S.items(): make(k,seed,secs,fn)
