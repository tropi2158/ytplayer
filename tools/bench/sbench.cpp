#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <cmath>
#include <vector>
#include <string>
extern "C" void* split_open(const char*,int,int,int); extern "C" int split_run(void*,const float*,float*); extern "C" void split_close(void*);
static double now(){ return std::chrono::duration<double>(std::chrono::steady_clock::now().time_since_epoch()).count(); }
static std::vector<float> rd(std::string p,size_t n){ std::vector<float> v(n); FILE*f=fopen(p.c_str(),"rb"); if(!f||fread(v.data(),4,n,f)!=n) printf("RES read fail %s\n",p.c_str()); if(f)fclose(f); return v; }
int main(int c,char**v){ int T=atoi(v[3]),th=atoi(v[4]); size_t n=4*2048*(size_t)T; double t0=now(); void*h=split_open(v[1],2048,T,th); if(!h){printf("RES open fail\n");return 1;} double load=now()-t0,b=1e9; std::string er;
  std::vector<float> y(n); for(int k:{0,1,0}){ auto x=rd(std::string(v[2])+".x"+std::to_string(k)+".raw",n),r=rd(std::string(v[2])+".y"+std::to_string(k)+".raw",n); double t=now(); int e=split_run(h,x.data(),y.data()); b=std::min(b,now()-t); double a=0,q=0; for(size_t i=0;i<n;i++){ a+=(y[i]-r[i])*(double)(y[i]-r[i]); q+=r[i]*(double)r[i]; } char s[40]; snprintf(s,40," %d:%.1f",e,10*log10(a/q)); er+=s; }
  FILE*f=fopen("/proc/self/status","r"); char l[256]; long hwm=0; while(f&&fgets(l,256,f)) if(!strncmp(l,"VmHWM",5)) hwm=atol(l+6)/1024; split_close(h);
  printf("RES %s th%d load %.2f run %.2fs x%.3f peak %ldMB err%s\n",v[2],th,load,b,b/(1024.0*(T-1)/44100),hwm,er.c_str()); }
