import sys,time,numpy as np,resource
import MNN
f,T,th,prec=sys.argv[1],int(sys.argv[2]),int(sys.argv[3]),sys.argv[4]
x=np.random.default_rng(1).standard_normal((1,4,2048,T)).astype(np.float32); np.save('x.npy',x)
it=MNN.nn.create_runtime_manager(({'backend':'CPU','precision':prec,'numThread':th},))
m=MNN.nn.load_module_from_file(f,[],[],runtime_manager=it)
b=9e9
for i in range(4):
    v=MNN.expr.const(x,[1,4,2048,T],MNN.expr.NCHW); t=time.time(); y=m.forward(v); y=MNN.expr.convert(y,MNN.expr.NCHW); r=np.array(y.read()); b=min(b,time.time()-t)
sec=1024*(T-1)/44100
print(f'RES MNN {f} {prec} th{th} run {b:.2f}s x{b/sec:.3f} peak {resource.getrusage(resource.RUSAGE_SELF).ru_maxrss//1024}MB check {np.abs(r).sum():.1f}',flush=True)
