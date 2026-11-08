"""Read the simple UTF-8 key=value adapter manifests also consumed by Gradle."""
from pathlib import Path


def read_properties(path):
    return dict(line.strip().split('=', 1) for line in path.read_text(encoding='utf-8').splitlines()
                if line.strip() and not line.lstrip().startswith('#'))


def load_adapters(root):
    return {path.parent.name: read_properties(path)
            for path in sorted((Path(root) / 'adapters').glob('*/adapter.properties'))}


def combined_members(root):
    return {key: value for key, value in load_adapters(root).items()
            if value.get('template') != 'true'}


def load_builds(root):
    builds = load_adapters(root)
    path = Path(root) / 'bundles/all/build.properties'
    if path.is_file():
        members = combined_members(root)
        if not members:
            raise ValueError('The all build requires at least one real adapter')
        builds['all'] = dict(read_properties(path), adapterKeys=','.join(members),
                             targetPackages=','.join(item['targetPackage'] for item in members.values()))
    return builds


if __name__ == '__main__':
    import json
    print(json.dumps(load_builds(Path(__file__).resolve().parents[1])))
