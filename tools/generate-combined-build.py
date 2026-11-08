"""Generate the all flavor from independent adapters; fail on conflicting files/manifest values."""
from pathlib import Path
import argparse
import xml.etree.ElementTree as ET
from adapter_metadata import combined_members

ANDROID = 'http://schemas.android.com/apk/res/android'
TOOLS = 'http://schemas.android.com/tools'
ET.register_namespace('android', ANDROID)
ET.register_namespace('tools', TOOLS)
SKIP = {'AndroidManifest.xml', 'res/values/adaptation.xml', 'assets/xposed_init',
        'assets/xposed_scope', 'resources/META-INF/xposed/scope.list',
        'java/io/github/offlineglass/hook/adapters/AppAdaptation.kt'}


def merge_manifest(target, source):
    for key, value in source.attrib.items():
        if key in target.attrib and target.attrib[key] != value:
            raise ValueError(f'Conflicting manifest attribute: {key}')
        target.set(key, value)
    for child in source:
        name = child.get(f'{{{ANDROID}}}name')
        if name is None and child.tag not in {'application', 'queries', 'uses-sdk'}:
            # Separate intent filters/queries must not become one broader filter.
            match = next((item for item in target
                          if ET.tostring(item) == ET.tostring(child)), None)
        else:
            identity = (child.tag, name)
            match = next((item for item in target
                          if (item.tag, item.get(f'{{{ANDROID}}}name')) == identity), None)
        if match is None:
            target.append(child)
        else:
            merge_manifest(match, child)


def generate(root, output):
    root, output = Path(root).resolve(), Path(output).resolve()
    # This directory is generated output only, never an adapter/common source directory.
    if not output.is_relative_to(root / 'app/build/generated'):
        raise ValueError('Combined output must stay under app/build/generated')
    members = combined_members(root)
    if not members:
        raise ValueError('No real adapters to combine')
    files = {}
    manifest = ET.Element('manifest')
    for key in members:
        source = root / 'adapters' / key / 'src/main'
        for path in sorted(source.rglob('*')):
            if not path.is_file():
                continue
            relative = path.relative_to(source).as_posix()
            if relative == 'AndroidManifest.xml':
                merge_manifest(manifest, ET.parse(path).getroot())
            if relative in SKIP:
                continue
            data = path.read_bytes()
            if relative in files and files[relative] != data:
                raise ValueError(f'Conflicting adapter file: {relative} ({key})')
            files[relative] = data
    prefix = 'io.github.offlineglass.hook.adapters'
    specs = ',\n        '.join(f'{prefix}.{key}.targetSpec' for key in members)
    adapters = ',\n        '.join(f"{prefix}.{key}.{value['adapterClass']}" for key, value in members.items())
    registry = (f'package {prefix}\n\n'
                'import io.github.offlineglass.targets.TargetSpec\n\n'
                'internal object AppAdaptation {\n'
                f'    val specs: List<TargetSpec> = listOf(\n        {specs}\n    )\n'
                f'    val adapters: List<TargetAdapter> = listOf(\n        {adapters}\n    )\n'
                '}\n')
    files['java/io/github/offlineglass/hook/adapters/AppAdaptation.kt'] = registry.encode('utf-8')
    targets = list(dict.fromkeys(value['targetPackage'] for value in members.values()))
    scope = ('\n'.join(targets) + '\n').encode('utf-8')
    files['assets/xposed_scope'] = scope
    files['resources/META-INF/xposed/scope.list'] = scope
    files['assets/xposed_init'] = b'io.github.offlineglass.hook.HookEntry\n'
    resources = ET.Element('resources')
    ET.SubElement(resources, 'string', name='app_name').text = 'LiquidTab · 全部适配'
    ET.SubElement(resources, 'string', name='xposed_description').text = '全部应用适配，LiquidGlass 27 标签栏。'
    scope_array = ET.SubElement(resources, 'array', name='xposedscope')
    for target in targets:
        ET.SubElement(scope_array, 'item').text = target
    files['res/values/adaptation.xml'] = ET.tostring(resources, encoding='utf-8', xml_declaration=True)
    files['AndroidManifest.xml'] = ET.tostring(manifest, encoding='utf-8', xml_declaration=True)
    output.mkdir(parents=True, exist_ok=True)
    for path in output.rglob('*'):
        if path.is_file() and path.relative_to(output).as_posix() not in files:
            if not path.resolve().is_relative_to(output):
                raise ValueError('Generated output contains an external link')
            path.unlink()
    for relative, data in files.items():
        path = output / relative
        if not path.resolve().is_relative_to(output):
            raise ValueError('Generated output contains an external link')
        path.parent.mkdir(parents=True, exist_ok=True)
        if not path.exists() or path.read_bytes() != data:
            path.write_bytes(data)
    return list(members)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument('--output', type=Path)
    args = parser.parse_args()
    print('Combined adapters: ' + ', '.join(generate(args.root,
        args.output or args.root / 'app/build/generated/all/main')))
