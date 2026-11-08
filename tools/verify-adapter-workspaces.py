"""Verify source boundaries, identities and all scopes, including newly generated adapters."""
import argparse
from pathlib import Path
import re
import xml.etree.ElementTree as ET
from adapter_metadata import load_adapters, load_builds


def verify_host_version_policy(source):
    text = source.read_text(encoding='utf-8')
    direct_gate = r'\b(?:longVersionCode|versionCode|getLongVersionCode\s*\(\s*\))\s*(?:==|!=|>=|<=|>|<)\s*\d'
    name_gate = r'\bversionName\s*(?:==|!=)\s*["\']\d'
    version_predicate = r'\b(?:fun|boolean)\s+(?:supports|isSupported\w*|isHeyboxBuild\w*)\s*\([^)]*\bversion(?:Code|Name)?\b'
    assert not any(re.search(pattern, text) for pattern in (direct_gate, name_gate, version_predicate)), \
        f'Host version gate: {source}; resolve runtime capabilities instead'


def verify(root):
    adapters = load_adapters(root)
    assert 'generic' in adapters, 'Missing generic template'
    application_ids = set()
    for key, metadata in adapters.items():
        assert metadata.get('melox') == 'true', f'{key}: default MeloX metadata is required for APK verification'
        application_id = metadata['applicationId']
        assert application_id not in application_ids, f'Duplicate application ID: {application_id}'
        application_ids.add(application_id)
        assert int(metadata['versionCode']) > 0
        assert metadata['versionName']
        target = metadata['targetPackage']
        main = root / 'adapters' / key / 'src/main'
        base = main / 'java/io/github/offlineglass/hook/adapters'
        spec = (base / key / 'TargetSpec.kt').read_text(encoding='utf-8')
        assert re.search(r'TargetSpec\(\s*"' + re.escape(key) + r'",\s*"' + re.escape(target) + '"', spec), key
        registry = (base / 'AppAdaptation.kt').read_text(encoding='utf-8')
        assert f'adapters.{key}.targetSpec' in registry, key
        assert metadata['adapterClass'] in registry, key
        for source in main.rglob('*'):
            if source.suffix in ('.kt', '.java'):
                verify_host_version_policy(source)
        for source in (root / 'adapters' / key / 'src').rglob('*.kt'):
            references = re.findall(r'io\.github\.offlineglass\.hook\.adapters\.([a-z][a-z0-9]*)\.', source.read_text(encoding='utf-8'))
            assert all(other == key for other in references), f'Cross-adapter reference: {source}'
        for scope in ('assets/xposed_scope', 'resources/META-INF/xposed/scope.list'):
            assert (main / scope).read_text(encoding='utf-8').split() == [target], (key, scope)
        resources = ET.parse(main / 'res/values/adaptation.xml')
        assert [item.text for item in resources.findall('./array[@name="xposedscope"]/item')] == [target], key
        print(f'PASS: {key} identity, source boundaries, registry and scopes')
    common = root / 'common/src/main'
    assert not (common / 'assets/xposed_scope').exists()
    assert not (common / 'resources/META-INF/xposed/scope.list').exists()
    assert not list((common / 'java').rglob('TargetSpec.kt'))
    for source in (common / 'java').rglob('*.kt'):
        verify_host_version_policy(source)
        assert not re.search(r'io\.github\.offlineglass\.hook\.adapters\.[a-z][a-z0-9]*\.', source.read_text(encoding='utf-8')), f'Core imports adapter: {source}'
    assert not list((root / 'app/src').rglob('*.kt')), 'Stale sources in app/src'
    combined = load_builds(root).get('all')
    if combined:
        assert combined['applicationId'] not in application_ids, 'Combined build must have its own application ID'
        assert combined.get('combined') == 'true' and int(combined['versionCode']) > 0
        members = combined['adapterKeys'].split(',')
        targets = combined['targetPackages'].split(',')
        assert members and 'generic' not in members
        assert len(targets) == len(set(targets)), 'Combined target scopes must be unique'
        print('PASS: all build identity and real-adapter scope union')
    print('PASS: common has no concrete adapter imports/scopes; app contains no duplicate sources')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, default=Path(__file__).resolve().parents[1])
    verify(parser.parse_args().root)
