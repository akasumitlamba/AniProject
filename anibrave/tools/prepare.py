"""Version-pinned integration hooks. Fail rather than guessing changed upstream bytecode."""
from pathlib import Path
from app_resources import configure_tasks, write_icon_placement
from upstream_hooks import remove_shortcut_close, bootstrap_shortcut_controls, verify_native_initialization
import re
import os
import json
import shutil
import xml.etree.ElementTree as ET

BASE = Path(__file__).resolve().parents[1]
WORK = Path(os.environ.get('ANIBRAVE_ENGINE_WORK', str(BASE)))
DECODED = WORK / 'decoded' / 'smali_classes5'
PATCH = WORK / 'compiled' / 'patches'
RES = WORK / 'resources'
NS = 'http://schemas.android.com/apk/res/android'
PACKAGE = os.environ.get('ANIBRAVE_PACKAGE', 'app.anibrave.main')  # QA builds install side by side
SYMBOLS = json.loads((BASE / 'engine-symbols.json').read_text())['symbols']
ET.register_namespace('android', NS)

def rewrite(relative, transform):
    source = DECODED / relative
    text = source.read_text(encoding='utf-8')
    changed = transform(text)
    if changed == text:
        raise RuntimeError(f'Expected upstream hook missing: {relative}')
    target = PATCH / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(changed, encoding='utf-8')

def replace_method(text, signature, body):
    pattern = r'(?m)^\.method ' + re.escape(signature) + r'\n.*?^\.end method'
    changed, count = re.subn(pattern, '.method '+signature+'\n'+body+'\n.end method', text, flags=re.S|re.M)
    if count != 1: raise RuntimeError(f'Expected exactly one method: {signature}, got {count}')
    return changed

def inject(text, signature, instructions):
    pattern = r'(?m)(^\.method ' + re.escape(signature) + r'\n\s+\.locals \d+\n)'
    changed, count = re.subn(pattern, lambda m:m[1]+instructions+'\n', text)
    if count != 1: raise RuntimeError(f'Missing integration method: {signature}')
    return changed

def devtools(text):
    text = replace_method(text, 'public static checkDebugPermission(II)Z', '''    .locals 1
    invoke-static {}, Landroid/os/Process;->myUid()I
    move-result v0
    if-ne p1, v0, :denied
    const/4 v0, 0x1
    return v0
    :denied
    const/4 v0, 0x0
    return v0''')
    return replace_method(text, 'public final a()V', '''    .locals 2
    iget-wide v0, p0, Lorg/chromium/chrome/browser/DevToolsServer;->b:J
    invoke-static {p0, v0, v1}, Lapp/anibrave/AniRuntime;->server(Ljava/lang/Object;J)V
    return-void''')

rewrite('org/chromium/chrome/browser/DevToolsServer.smali', devtools)
def prefix(text):
    verify_native_initialization(text, SYMBOLS['jni.devtoolsInitSelector'])
    before='const-string v4, "chrome"'
    if text.count(before)!=1:raise RuntimeError('DevTools socket prefix changed')
    return text.replace(before,'const-string v4, "anibrave"')
rewrite(SYMBOLS['class.devtoolsPrefix'] + '.smali', prefix)

def activity(text):
    text=inject(text,'public final onResume()V','    invoke-static/range {p0 .. p0}, Lapp/anibrave/AniRuntime;->resume(Landroid/app/Activity;)V')
    return inject(text,'public final onNewIntent(Landroid/content/Intent;)V','    invoke-static/range {p0 .. p1}, Lapp/anibrave/AniRuntime;->intent(Landroid/app/Activity;Landroid/content/Intent;)V')
rewrite('org/chromium/chrome/browser/ChromeTabbedActivity.smali',activity)
rewrite('org/chromium/content_public/browser/LoadUrlParams.smali',lambda text:inject(text,'public constructor <init>(ILjava/lang/String;)V','''    invoke-static/range {p2 .. p2}, Lapp/anibrave/AniRuntime;->blankNewTab(Ljava/lang/String;)Ljava/lang/String;
    move-result-object p2'''))
rewrite('org/chromium/chrome/browser/customtabs/FullScreenCustomTabActivity.smali',lambda text:inject(bootstrap_shortcut_controls(remove_shortcut_close(text),SYMBOLS['fullscreen.ready']),'public final '+SYMBOLS['fullscreen.ready']+'()V','    invoke-static/range {p0 .. p0}, Lapp/anibrave/AniRuntime;->resume(Landroid/app/Activity;)V'))

# Preserve classes/component names; change install identity, permissions, provider authorities.
manifest=RES/'AndroidManifest.xml'
tree=ET.parse(manifest);root=tree.getroot()
root.set('package',PACKAGE)
upstream=json.loads((BASE/'upstream.json').read_text())
version=json.loads((BASE/'version.json').read_text())
root.set('{'+NS+'}versionName',version['name'])
root.set('{'+NS+'}versionCode',str(version['code']))
app=root.find('application')
engine_meta=next((n for n in app.findall('meta-data') if n.get('{'+NS+'}name')=='app.anibrave.BRAVE_VERSION'),None)
if engine_meta is None: engine_meta=ET.SubElement(app,'meta-data')
engine_meta.set('{'+NS+'}name','app.anibrave.BRAVE_VERSION')
engine_meta.set('{'+NS+'}value',upstream['tag'][1:])
app.set('{'+NS+'}label','AniBrave' if PACKAGE=='app.anibrave.main' else 'AniBrave QA')
app.set('{'+NS+'}allowBackup','false')
app.set('{'+NS+'}icon','@mipmap/anibrave_icon')
app.set('{'+NS+'}roundIcon','@mipmap/anibrave_icon')
if not any(node.get('{'+NS+'}name')=='app.anibrave.ShortcutLaunchActivity' for node in app.findall('activity')):
    ET.SubElement(app,'activity',{'{'+NS+'}name':'app.anibrave.ShortcutLaunchActivity','{'+NS+'}exported':'true','{'+NS+'}theme':'@android:style/Theme.NoDisplay','{'+NS+'}excludeFromRecents':'true'})
configure_tasks(app)
for node in root.iter():
    for key,value in list(node.attrib.items()):
        if value.startswith('com.brave.browser'):
            node.set(key,value.replace('com.brave.browser',PACKAGE))
tree.write(manifest,encoding='utf-8',xml_declaration=True)
for file in list((RES/'res').glob('values*/strings.xml')) + list((RES/'res'/'xml').glob('*.xml')):
    text=file.read_text(encoding='utf-8')
    changed=text.replace('com.brave.browser',PACKAGE)
    changed=re.sub(r'(<string name="'+re.escape(SYMBOLS['res.string.appName'])+r'">).*?(</string>)',r'\1'+('AniBrave' if PACKAGE=='app.anibrave.main' else 'AniBrave QA')+r'\2',changed)
    if changed!=text:file.write_text(changed,encoding='utf-8')

# Transparent lion shared with AniHome; avoid the former baked-in black card.
shutil.copyfile(BASE/'assets'/'anibrave-lion.png',RES/'res'/'drawable'/'anibrave_lion.png')
(RES/'res'/'drawable'/'anibrave_icon.xml').write_text('''<?xml version="1.0" encoding="utf-8"?>
<bitmap xmlns:android="http://schemas.android.com/apk/res/android" android:src="@drawable/anibrave_lion" android:gravity="fill" android:filter="true"/>
''',encoding='utf-8')
legacy=RES/'res'/'mipmap-anydpi';legacy.mkdir(exist_ok=True)
(legacy/'anibrave_icon.xml').write_text((RES/'res'/'drawable'/'anibrave_icon.xml').read_text(),encoding='utf-8')
adaptive=RES/'res'/'mipmap-anydpi-v26';adaptive.mkdir(exist_ok=True)
(RES/'res'/'drawable'/'anibrave_icon_background.xml').write_text('''<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle"><solid android:color="#FF7638"/></shape>
''',encoding='utf-8')
(adaptive/'anibrave_icon.xml').write_text('''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/anibrave_icon_background"/>
    <foreground><inset android:inset="16dp"><bitmap android:src="@drawable/anibrave_lion" android:gravity="fill" android:filter="true"/></inset></foreground>
</adaptive-icon>
''',encoding='utf-8')
write_icon_placement(RES/'res')
assets=RES/'assets'/'anibrave';assets.mkdir(exist_ok=True)
(assets/'playback.js').write_bytes((BASE/'src'/'playback.js').read_bytes())
(assets/'player.js').write_bytes((BASE/'src'/'player.js').read_bytes())
(assets/'tracking.js').write_bytes((BASE/'src'/'tracking.js').read_bytes())
(assets/'continuation.js').write_bytes((BASE/'src'/'continuation.js').read_bytes())
if not any(node.get('{'+NS+'}name')=='app.anibrave.HistoryImportActivity' for node in app.findall('activity')):
    ET.SubElement(app,'activity',{'{'+NS+'}name':'app.anibrave.HistoryImportActivity','{'+NS+'}exported':'true','{'+NS+'}configChanges':'orientation|screenSize','{'+NS+'}theme':'@android:style/Theme.Material.NoActionBar'})
    tree.write(manifest,encoding='utf-8',xml_declaration=True)
# Reserve native toolbar space beside the tab switcher, so Brave's layout and
# scrolling own the feature button instead of overlaying website content.
for key in ['res.layout.toolbar','res.layout.toolbarTablet']:
    path=RES/'res'/'layout'/(SYMBOLS[key]+'.xml')
    layout=ET.parse(path); element=layout.getroot()
    if not any(node.get('{'+NS+'}id')=='@+id/anibrave_features' for node in element.iter()):
        matches=[(parent,node) for parent in element.iter() for node in parent if node.get('{'+NS+'}id')=='@id/tab_switcher_button']
        if len(matches)!=1:raise RuntimeError('Expected native tab switcher in '+path.name)
        parent,tabs=matches[0]
        # Inherit the tab switcher's own toolbar-button style for this engine.
        style=tabs.get('style','').removeprefix('@style/')
        if not style:raise RuntimeError('Native tab switcher style missing in '+path.name)
        icon=ET.Element('ImageButton',{'{'+NS+'}id':'@+id/anibrave_features','{'+NS+'}src':'@drawable/anibrave_features','{'+NS+'}tint':'?android:attr/textColorPrimary','{'+NS+'}contentDescription':'AniBrave features','{'+NS+'}tooltipText':'AniBrave features','{'+NS+'}padding':'12dp','style':'@style/'+style})
        parent.insert(list(parent).index(tabs),icon)
        layout.write(path,encoding='utf-8',xml_declaration=True)
(RES/'res'/'drawable'/'anibrave_features.xml').write_text('''<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">
<path android:strokeColor="#FFFFFF" android:strokeWidth="2" android:strokeLineCap="round" android:pathData="M3,6H7M11,6H21M3,12H13M17,12H21M3,18H7M11,18H21M9,3V9M15,9V15M9,15V21"/>
</vector>''',encoding='utf-8')
print('Prepared five upstream bytecode hooks, separate package, AniBrave artwork and playback asset')
