#include <chrono>
#include <cstdio>
#include <cstring>
#include <cmath>
#include <string>
#include <vector>
#include <random>
#include <unordered_map>
#include "onnxruntime_cxx_api.h"
// bench model times mode threads
static double now(){ return std::chrono::duration<double>(std::chrono::steady_clock::now().time_since_epoch()).count(); }
int main(int c,char**v){
  std::string model=v[1]; int T=atoi(v[2]); std::string mode=v[3]; int th=atoi(v[4]);
  try{
    Ort::Env env(ORT_LOGGING_LEVEL_ERROR,"b"); Ort::SessionOptions o;
    OrtGetApiBase()->GetApi(ORT_API_VERSION)->AddFreeDimensionOverrideByName(o,"batch_size",1);
    if(mode=="now"){ o.SetIntraOpNumThreads(th); o.DisableCpuMemArena(); o.DisableMemPattern(); }
    if(mode=="cpu"){ o.SetIntraOpNumThreads(th); }
    if(mode=="xnn"){ o.SetIntraOpNumThreads(1); o.AddConfigEntry("session.intra_op.allow_spinning","0"); std::unordered_map<std::string,std::string> p{{"intra_op_num_threads",std::to_string(th)}}; o.AppendExecutionProvider("XNNPACK",p); }
    if(mode=="xnnt"){ o.SetIntraOpNumThreads(th); std::unordered_map<std::string,std::string> p{{"intra_op_num_threads",std::to_string(th)}}; o.AppendExecutionProvider("XNNPACK",p); }
    double t0=now(); Ort::Session s(env,model.c_str(),o); double load=now()-t0;
    Ort::AllocatorWithDefaultOptions a; auto in=s.GetInputNameAllocated(0,a); auto out=s.GetOutputNameAllocated(0,a);
    size_t n=4*2048*(size_t)T; std::vector<float> x(n); std::mt19937 r(1); std::normal_distribution<float> d(0,1); for(auto&f:x) f=d(r);
    int64_t sh[4]={1,4,2048,T}; auto mi=Ort::MemoryInfo::CreateCpu(OrtArenaAllocator,OrtMemTypeDefault);
    const char* ins[]={in.get()}; const char* outs[]={out.get()}; double best=1e9; double sum=0;
    for(int i=0;i<3;i++){ auto t=Ort::Value::CreateTensor<float>(mi,x.data(),n,sh,4); double b=now(); auto y=s.Run(Ort::RunOptions{nullptr},ins,&t,1,outs,1); best=std::min(best,now()-b); const float*p=y[0].GetTensorData<float>(); sum=0; for(size_t k=0;k<n;k++) sum+=std::fabs(p[k]); }
    FILE*f=fopen("/proc/self/status","r"); char l[256]; long hwm=0; while(f&&fgets(l,256,f)) if(!strncmp(l,"VmHWM",5)) hwm=atol(l+6)/1024; 
    double sec=1024.0*(T-1)/44100; printf("RES %-5s th%d load %.1fs run %.2fs  x%.2f realtime  peak %ldMB  check %.1f\n",mode.c_str(),th,load,best,best/sec,hwm,sum); fflush(stdout);
  }catch(const std::exception&e){ printf("RES %-5s th%d FAIL %s\n",mode.c_str(),th,e.what()); }
}
