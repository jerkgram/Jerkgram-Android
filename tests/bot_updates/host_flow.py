"""Binary checks against compiled production Android/TL classes.
Usage: python3 tests/bot_updates/host_flow.py <compiled-production-classpath>
Does not require a device or exercise live MTProto delivery.
"""
from pathlib import Path
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET

root=Path(__file__).resolve().parents[2]
if len(sys.argv)!=2:
    raise SystemExit(__doc__)
with tempfile.TemporaryDirectory(prefix='jg-bot-updates-') as out:
    sources=[str(p) for p in Path(__file__).parent.glob('*Check.java')]
    subprocess.run(['javac','-cp',sys.argv[1],'-d',out,*sources],check=True)
    for source in sources:
        subprocess.run(['java','-cp',out+':'+sys.argv[1],Path(source).stem],check=True)
java=root/'TMessagesProj/src/main/java/org/telegram'
controller=(java/'messenger/MessagesController.java').read_text()
for name in ['TL_updateBotStopped','TL_updateBotMessageReactions']:
    assert name in controller.split('private int getUpdateType',1)[1].split('private static int getUpdatePts',1)[0]
    assert f'(({"TL_update."+name}) update).qts' in controller
connections=(java/'tgnet/ConnectionsManager.java').read_text()
assert 'error = JgRpcCancellation.read(buff, magic);' in connections
assert 'if (error == null) resp = object.deserializeResponse(buff, magic, true);' in connections
cell=(java/'ui/Cells/ChatMessageCell.java').read_text()
assert 'if (isEphemeral || messageObject.jgRetainedView && !messageObject.isPhoto()' in cell
assert 'jgRetainedOverlay.draw(canvas' in cell
assert 'ssb.append(getString(R.string.JgRetainedOneTime));' in cell
retained=(java/'messenger/JgRetainedMedia.java').read_text()
assert 'local.jgRetainedView=true' in retained and 'object.jgRetainedView = true' in retained
for locale in ['values','values-ru']:
    tree=ET.parse(root/f'TMessagesProj/src/main/res/{locale}/strings.xml')
    assert len(tree.findall('.//string[@name="JgRetainedOneTime"]'))==1
print('PASS source wiring: qts owners, cancellation callback path, retained marker and RU/EN resources')
