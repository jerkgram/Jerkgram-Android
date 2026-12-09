from pathlib import Path
import subprocess, tempfile, json
root = Path(__file__).resolve().parents[2]
src = root / 'TMessagesProj/src/main/java/org/telegram/messenger/analytics'
with tempfile.TemporaryDirectory() as tmp:
    payload = Path(tmp) / 'payload.json'
    sources = [p for p in src.glob('*.java') if p.name != 'AnalyticsRuntime.java']
    subprocess.run(['javac', '-d', tmp, *map(str,sources), str(Path(__file__).with_name('AnalyticsTest.java'))],check=True)
    subprocess.run(['java','-cp',tmp,'org.telegram.messenger.analytics.AnalyticsTest',str(payload)],check=True)
    data=json.loads(payload.read_text())
    assert set(data)=={'schema','platform','installationId','appVersion','build','osVersion','osMajor','deviceRegion','events'}
    assert data['schema']==3 and data['platform']=='android'
    assert isinstance(data['osMajor'],int) and isinstance(data['build'],str)
    for event in data['events']:
        assert set(event)=={'eventId','eventName','occurredAt'}
        assert event['occurredAt']=='1970-01-01T00:00:00.000Z'
    assert 'deviceModel' not in data  # invalid optional model is omitted
print('PASS JSON whitelist, field types, escaping, UTC milliseconds (owner-provided v3Ingest contract)')
