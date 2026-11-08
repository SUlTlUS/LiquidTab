"""Regression checks for creating adapters and enforcing isolation."""
import importlib.util
from pathlib import Path
import shutil
import tempfile
import unittest


def load_script(name):
    spec = importlib.util.spec_from_file_location(name.replace('-', '_'), Path(__file__).with_name(name))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module

create_adapter = load_script('new-adapter.py').create_adapter
verify = load_script('verify-adapter-workspaces.py').verify
ROOT = Path(__file__).resolve().parents[1]


class AdapterStructureTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        shutil.copytree(ROOT / 'adapters/generic', self.root / 'adapters/generic')

    def test_generator_escapes_display_name_and_registers_all_scopes(self):
        destination = create_adapter(self.root, 'sample', 'org.example.sample', '示例 & "$应用"')
        spec = (destination / 'src/main/java/io/github/offlineglass/hook/adapters/sample/TargetSpec.kt').read_text(encoding='utf-8')
        self.assertIn(r'\"\$应用\"', spec)
        verify(self.root)

    def test_rejects_overwrite_and_path_escape(self):
        for key in ('../escape', 'debug', 'con'):
            with self.assertRaises(ValueError):
                create_adapter(self.root, key, 'org.example.sample', 'Sample')
        create_adapter(self.root, 'sample', 'org.example.sample', 'Sample')
        with self.assertRaises(ValueError):
            create_adapter(self.root, 'sample', 'org.example.sample', 'Overwrite')

    def test_detects_cross_adapter_reference(self):
        destination = create_adapter(self.root, 'sample', 'org.example.sample', 'Sample')
        source = destination / 'src/main/java/Foreign.kt'
        source.write_text('import io.github.offlineglass.hook.adapters.generic.GenericAdapter', encoding='utf-8')
        with self.assertRaisesRegex(AssertionError, 'Cross-adapter'):
            verify(self.root)

    def test_detects_scope_drift(self):
        destination = create_adapter(self.root, 'sample', 'org.example.sample', 'Sample')
        (destination / 'src/main/assets/xposed_scope').write_text('org.other.app', encoding='utf-8')
        with self.assertRaises(AssertionError):
            verify(self.root)

    def test_rejects_host_version_gates(self):
        destination = create_adapter(self.root, 'sample', 'org.example.sample', 'Sample')
        source = destination / 'src/main/java/VersionGate.kt'
        for text in (
            'val enabled = packageInfo.longVersionCode == 123456L',
            'val enabled = packageInfo.versionName == "1.2.3"',
            'fun supports(version: Long) = version == 123456L',
        ):
            source.write_text(text, encoding='utf-8')
            with self.assertRaisesRegex(AssertionError, 'Host version gate'):
                verify(self.root)

    def test_allows_sdk_guards_version_logging_and_cache_keys(self):
        destination = create_adapter(self.root, 'sample', 'org.example.sample', 'Sample')
        source = destination / 'src/main/java/VersionInfo.kt'
        source.write_text('val api = Build.VERSION.SDK_INT >= 35\n'
                          'val cacheKey = "contract-" + info.longVersionCode\n'
                          'val message = info.versionName ?: "unknown"', encoding='utf-8')
        verify(self.root)


if __name__ == '__main__':
    unittest.main()
