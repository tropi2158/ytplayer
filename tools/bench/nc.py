import sys,time,numpy as np,resource,ncnn,glob
p,T,th,fp16=sys.argv[1],int(sys.argv[2]),int(sys.argv[3]),sys.argv[4]=='16'
x=np.random.default_rng(1).standard_normal((1,4,2048,T)).astype(np.float32); ref=np.load('ref.npy')
n=ncnn.Net(); n.opt.num_threads=th; n.opt.use_fp16_packed=fp16; n.opt.use_fp16_storage=fp16; n.opt.use_fp16_arithmetic=fp16
n.load_param(p+'.ncnn.param'); n.load_model(p+'.ncnn.bin'); b=9e9
for i in range(3):
    t=time.time(); e=n.create_extractor(); e.input('in0',ncnn.Mat(x[0]).clone()); r,o=e.extract('out0'); y=np.array(o); b=min(b,time.time()-t)
sec=1024*(T-1)/44100
print(f'RES ncnn {p} fp{16 if fp16 else 32} th{th} run {b:.2f}s x{b/sec:.3f} peak {resource.getrusage(resource.RUSAGE_SELF).ru_maxrss//1024}MB shape {y.shape} err {10*np.log10(((y.reshape(ref.shape)-ref)**2).mean()/(ref**2).mean()):.1f}dB',flush=True)
