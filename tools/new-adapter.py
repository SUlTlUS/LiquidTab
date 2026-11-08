"""Create an isolated adapter from the buildable generic template (no core copies)."""
import argparse
from pathlib import Path
import re
from xml.sax.saxutils import escape


def create_adapter(root, key, package, name):
    if not re.fullmatch(r'[a-z][a-z0-9]*', key) or key in {
        'main', 'test', 'debug', 'release', 'androidtest', 'lint', 'generic', 'all',
        'as', 'break', 'class', 'continue', 'do', 'else', 'false', 'for', 'fun',
        'if', 'in', 'interface', 'is', 'null', 'object', 'package', 'return',
        'super', 'this', 'throw', 'true', 'try', 'typealias', 'typeof', 'val',
        'var', 'when', 'while',
        'con', 'prn', 'aux', 'nul', *(f'com{i}' for i in range(1, 10)),
        *(f'lpt{i}' for i in range(1, 10)),
    } or key.startswith('test'):
        raise ValueError('Use a lowercase alphanumeric adapter key, not a reserved source-set/device name.')
    if not re.fullmatch(r'[a-zA-Z][\w]*(?:\.[a-zA-Z][\w]*)+', package, re.ASCII):
        raise ValueError('Expected a dotted Android target package.')
    if not name.strip() or any(ord(char) < 32 for char in name):
        raise ValueError('Display name must be nonempty and contain no control characters.')
    destination = root / 'adapters' / key
    if destination.exists():
        raise ValueError(f'Adapter already exists: {key}')
    class_name = key.capitalize() + 'Adapter'
    template = root / 'adapters/generic'
    files = {}
    for source in template.rglob('*'):
        if not source.is_file():
            continue
        relative = str(source.relative_to(template)).replace('generic', key).replace('GenericAdapter', class_name)
        content = source.read_text(encoding='utf-8')
        if source.name == 'adapter.properties':
            content = content.replace('template=true\n', '')
        content = content.replace('com.example.target', package).replace('GenericAdapter', class_name)
        content = content.replace('generic', key)
        if source.suffix == '.xml':
            android_name = name.replace('\\', '\\\\').replace("'", r"\'").replace('"', r'\"')
            content = content.replace('Generic', escape(android_name))
        elif source.suffix == '.kt':
            kotlin_name = name.replace('\\', '\\\\').replace('"', '\\"').replace('$', '\\$')
            content = content.replace('"Generic"', '"' + kotlin_name + '"')
        files[relative] = content
    for relative, content in files.items():
        target = destination / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding='utf-8', newline='\n')
    return destination


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('key', help='Lowercase unique flavor key, e.g. example')
    parser.add_argument('--package', required=True, help='Target app package')
    parser.add_argument('--name', required=True, help='Display name')
    args = parser.parse_args()
    try:
        destination = create_adapter(Path(__file__).resolve().parents[1], args.key, args.package, args.name)
    except ValueError as error:
        parser.error(str(error))
    print(f'Created {destination}')
    print(f'Build: .\\gradlew.bat :app:assemble{args.key.capitalize()}Debug')
    print('Add target-specific hints/hooks before claiming device support.')


if __name__ == '__main__':
    main()
