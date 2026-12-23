import sys,time,numpy as np,wave
def spec(n,T,path,at):
    w=wave.open(path); r=w.getframerate(); d=np.frombuffer(w.readframes(w.getnframes()),np.int16).reshape(-1,w.getnchannels()).astype(np.float32)/32768
    if w.getnchannels()==1: d=np.repeat(d,2,1)
    d=d[int(at*r):]; L=1024*(T-1)+n; d=np.pad(d,((0,max(0,L-len(d))),(0,0)))[:L]
    win=np.hanning(n+1)[:-1].astype(np.float32); x=np.empty((1,4,2048,T),np.float32)
    for c in range(2):
        X=np.fft.rfft(np.stack([d[k*1024:k*1024+n,c]*win for k in range(T)]),axis=-1)[:,:2048]; x[0,c*2]=X.real.T; x[0,c*2+1]=X.imag.T
    return x
if sys.argv[1]=='ref':
    import onnxruntime as o; o.set_default_logger_severity(3)
    for f,n,T in(('UVR_MDXNET_9482',6144,256),('kuielab_b_drums',4096,128)):
        s=o.InferenceSession(f+'.onnx')
        for k,at in enumerate((0,8)): x=spec(n,T,'song.wav',at); np.save(f'{f}.x{k}',x); np.save(f'{f}.y{k}',s.run(None,{s.get_inputs()[0].name:x})[0])
        print('RES in',np.abs(x).max(),'out',np.abs(np.load(f'{f}.y0.npy')).max())
else:
    import MNN
    f,T,th,prec,wino=sys.argv[1],int(sys.argv[2]),int(sys.argv[3]),sys.argv[4],int(sys.argv[5]); g=f.split('.')[0]; sc=float(sys.argv[6]) if len(sys.argv)>6 else 1
    rt=MNN.nn.create_runtime_manager(({'backend':'CPU','precision':prec,'numThread':th},))
    if wino>=0: rt.set_hint(3,wino)
    m=MNN.nn.load_module_from_file(f,[],[],runtime_manager=rt); b=9e9; er=[]
    for k in (0,1,0):
        x=np.load(f'{g}.x{k}.npy')*sc; ref=np.load(f'{g}.y{k}.npy'); v=MNN.expr.const(x,[1,4,2048,T],MNN.expr.NCHW); t=time.time(); y=np.array(MNN.expr.convert(m.forward(v),MNN.expr.NCHW).read()).reshape(ref.shape)/sc; b=min(b,time.time()-t); er.append(10*np.log10(((y-ref)**2).mean()/(ref**2).mean()+1e-12))
    print(f'RES {f} {prec} wino{wino} scale{sc} th{th} {b:.2f}s x{b/(1024*(T-1)/44100):.3f} err '+' '.join('%.1f'%e for e in er),flush=True)
