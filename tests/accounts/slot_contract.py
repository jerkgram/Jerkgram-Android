"""Exercise production native slot lookup concurrently above the former five-slot cap."""
from pathlib import Path
import subprocess, tempfile
root = Path(__file__).resolve().parents[2]
c = (root/'TMessagesProj/jni/tgnet/ConnectionsManager.cpp').read_text()
h = (root/'TMessagesProj/jni/tgnet/ConnectionsManager.h').read_text()
u = (root/'TMessagesProj/src/main/java/org/telegram/messenger/UserConfig.java').read_text()
method = c[c.index('ConnectionsManager& ConnectionsManager::getInstance'):c.index('int ConnectionsManager::callEvents')]
envs = h[h.index('class JgAccountEnvironments'):h.index('extern JgAccountEnvironments')]
assert 'MAX_ACCOUNT_COUNT = JgAccountSlots.capacity()' in u
assert 'MAX_ACCOUNT_DEFAULT_COUNT = MAX_ACCOUNT_COUNT' in u
assert 'new UserConfig[UserConfig.MAX_ACCOUNT_COUNT]' in u
wrapper=(root/'TMessagesProj/jni/TgNetWrapper.cpp').read_text()
assert wrapper.index('.setDelegate(new Delegate())') < wrapper.index('.init((uint32_t) version')
assert 'MAX_ACCOUNT_COUNT' not in wrapper
with tempfile.TemporaryDirectory() as td:
    p=Path(td)/'slots.cpp'
    p.write_text('''#include <map>
#include <memory>
#include <mutex>
#include <thread>
#include <vector>
#include <cassert>
#include <cstdint>
#include <cstdlib>
struct JNIEnv {};
struct ConnectionsManager {int id; explicit ConnectionsManager(int n):id(n){} static ConnectionsManager& getInstance(int32_t);};
'''+method+envs+'''
int main(){
JgAccountEnvironments env; JNIEnv a,b;
env[4]=&a; auto *stable=&env[4];
std::vector<std::thread> ts;
for(int t=0;t<8;t++) ts.emplace_back([t,&env]{
 for(int n=0;n<200;n++) for(int i=0;i<64;i++) {
 auto& m=ConnectionsManager::getInstance(i); assert(m.id==i);
 assert(&m==&ConnectionsManager::getInstance(i));
 // map insertion itself is synchronized; each account owns its JNI pointer.
 if(i%8==t && i!=4) env[i]=nullptr;
 }
});
for(auto& t:ts)t.join();
env[63]=&b; assert(env[4]==&a && &env[4]==stable && env[63]==&b);
assert(&ConnectionsManager::getInstance(4)!=&ConnectionsManager::getInstance(5));
}
''')
    subprocess.run(['g++','-std=c++17','-pthread','-O2',str(p),'-o',td+'/slots'],check=True)
    subprocess.run([td+'/slots'],check=True)
print('PASS: concurrent native slots 0..63, stable JNI slots, no fifth-account alias, equal free capacity')
