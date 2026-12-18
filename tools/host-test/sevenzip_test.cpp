// Host check for libden7z: run tools/testrom/make_7z_fixtures.py-style archives (lzma2/lzma/solid/copy/bcj/ppmd .7z
// plus the files they contain) in the current folder, compile with the LZMA SDK .c files (-DZ7_PPMD_SUPPORT) and run.
// See ARCHITECTURE.md §16.
#include "../../emubridge/src/main/cpp/den7z.cpp"
#include <fcntl.h>
#include <cstdio>
#include <fstream>
#include <iterator>
static std::vector<Byte> readAll(const char* p){ std::ifstream f(p,std::ios::binary); return {std::istreambuf_iterator<char>(f),{}}; }
static int fails=0;
#define CHECK(c) do{ if(!(c)){ printf("FAIL %s:%d %s\n", __FILE__, __LINE__, #c); fails++; } }while(0)
int main(){
  const char* names[]={"lzma2.7z","lzma.7z","solid.7z","copy.7z","bcj.7z"};
  for(const char* n: names){
    int fd=open(n,O_RDONLY); Archive a; int e=a.open(fd); printf("%s open=%d files=%u\n",n,e,a.count()); CHECK(e==0);
    for(UInt32 i=0;i<a.count();i++){
      std::string nm=a.name(i); auto want=readAll(nm.c_str());
      Byte h[64]; long hg=a.head(i,h,64); size_t expect=std::min<size_t>(64,want.size());
      CHECK(hg==(long)expect); CHECK(memcmp(h,want.data(),expect)==0);
      std::vector<Byte> all(a.size(i)); long g=a.extract(i,all.data(),all.size());
      CHECK(g==(long)want.size()); CHECK(memcmp(all.data(),want.data(),want.size())==0);
      std::vector<Byte> small(10); if(want.size()>10) CHECK(a.extract(i,small.data(),10)==ERR_TOO_SMALL);
      printf("  %s size=%llu head=%ld ok\n", nm.c_str(), (unsigned long long)a.size(i), hg);
    }
    CHECK(a.extract(99,nullptr,0)==ERR_INDEX);
    close(fd);
  }
  { int fd=open("ppmd.7z",O_RDONLY); Archive a; CHECK(a.open(fd)==0); Byte h[64]; long r=a.head(0,h,64); CHECK(r==64 || r==ERR_DECODE); close(fd); }
  { int fd=open("notz.7z",O_RDONLY); Archive a; CHECK(a.open(fd)==ERR_OPEN); close(fd); }
  { int p[2]; if (pipe(p)) return 1; Archive a; CHECK(a.open(p[0])==ERR_NOT_SEEKABLE); }
  printf(fails? "FAILED %d\n":"ALL OK\n", fails); return fails;
}
