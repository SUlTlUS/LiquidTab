"""Exercise generated scope/registry union and collision/cleanup safety with isolated fixtures."""
from pathlib import Path
import importlib.util
import shutil
import tempfile
import unittest
import xml.etree.ElementTree as ET
from adapter_metadata import combined_members


def load(name):
    spec = importlib.util.spec_from_file_location(name, Path(__file__).with_name(name + '.py'))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


generate = load('generate-combined-build').generate
create_adapter = load('new-adapter').create_adapter
ROOT = Path(__file__).resolve().parents[1]


class CombinedBuildTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        shutil.copytree(ROOT / 'adapters/generic', self.root / 'adapters/generic')
        for key in ('alpha', 'beta'):
            create_adapter(self.root, key, 'org.example.' + key, key)
        self.output = self.root / 'app/build/generated/all/main'

    def test_union_uses_one_entry_and_excludes_template(self):
        self.assertEqual(['alpha', 'beta'], generate(self.root, self.output))
        targets = ['org.example.alpha', 'org.example.beta']
        for path in ('assets/xposed_scope', 'resources/META-INF/xposed/scope.list'):
            self.assertEqual(targets, (self.output / path).read_text().split())
        xml = ET.parse(self.output / 'res/values/adaptation.xml')
        self.assertEqual(targets, [x.text for x in xml.findall('./array/item')])
        self.assertEqual(['io.github.offlineglass.hook.HookEntry'],
                         (self.output / 'assets/xposed_init').read_text().split())
        registry = (self.output / 'java/io/github/offlineglass/hook/adapters/AppAdaptation.kt').read_text()
        self.assertIn('alpha.AlphaAdapter', registry)
        self.assertIn('beta.BetaAdapter', registry)
        self.assertNotIn('generic', registry)
        self.assertEqual(2, len(combined_members(self.root)))

    def test_conflicting_resource_fails_before_overwriting_output(self):
        for key in ('alpha', 'beta'):
            path = self.root / f'adapters/{key}/src/main/res/values/shared.xml'
            path.write_text(f'<resources><string name="shared">{key}</string></resources>')
        with self.assertRaisesRegex(ValueError, 'Conflicting adapter file'):
            generate(self.root, self.output)
        self.assertFalse(self.output.exists())

    def test_duplicate_manifest_nodes_merge_without_duplicate_permission(self):
        text = '<manifest xmlns:android="http://schemas.android.com/apk/res/android"><uses-permission android:name="same.permission"/></manifest>'
        for key in ('alpha', 'beta'):
            (self.root / f'adapters/{key}/src/main/AndroidManifest.xml').write_text(text)
        generate(self.root, self.output)
        self.assertEqual(1, len(ET.parse(self.output / 'AndroidManifest.xml').findall('uses-permission')))

    def test_removed_adapter_is_removed_from_generated_output(self):
        generate(self.root, self.output)
        (self.root / 'adapters/beta/adapter.properties').unlink()
        generate(self.root, self.output)
        self.assertFalse((self.output / 'java/io/github/offlineglass/hook/adapters/beta').joinpath('BetaAdapter.kt').exists())
        self.assertEqual(['org.example.alpha'], (self.output / 'assets/xposed_scope').read_text().split())

    def test_distinct_intent_filters_are_not_broadened_by_merging(self):
        for key in ('alpha', 'beta'):
            text = ('<manifest xmlns:android="http://schemas.android.com/apk/res/android">'
                    '<application><activity android:name="SharedActivity"><intent-filter>'
                    f'<action android:name="{key}.ACTION"/>'
                    '</intent-filter></activity></application></manifest>')
            (self.root / f'adapters/{key}/src/main/AndroidManifest.xml').write_text(text)
        generate(self.root, self.output)
        filters = ET.parse(self.output / 'AndroidManifest.xml').findall('./application/activity/intent-filter')
        self.assertEqual(2, len(filters))
        self.assertTrue(all(len(item.findall('action')) == 1 for item in filters))

    def test_output_cannot_replace_source_and_all_name_is_reserved(self):
        with self.assertRaises(ValueError):
            generate(self.root, self.root / 'adapters/alpha')
        with self.assertRaises(ValueError):
            create_adapter(self.root, 'all', 'org.example.all', 'All')


if __name__ == '__main__':
    unittest.main()
