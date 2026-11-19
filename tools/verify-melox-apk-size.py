"""Verify the Release font budget and optionally compare a signed APK to its baseline."""
import argparse
import hashlib
import json
from pathlib import Path
from zipfile import ZipFile


def inspect(apk, root):
    font_root = root / 'melox-tabbar/src/main/res/font'
    full_font = hashlib.sha256((font_root / 'mi_lan_pro_vf.ttf').read_bytes()).hexdigest()
    symbol_font = hashlib.sha256((font_root / 'sf_pro_subset.ttf').read_bytes()).hexdigest()
    fonts = []
    with ZipFile(apk) as archive:
        assert archive.read('META-INF/melox-tabbar/provenance.json'), 'Missing MeloX provenance'
        assert archive.read('META-INF/melox-tabbar/LICENSE-MaterialDesignIcons'), 'Missing Material Design Icons license'
        for entry in archive.infolist():
            if entry.filename.endswith(('.ttf', '.otf', '.ttc')):
                fonts.append({
                    'path': entry.filename,
                    'bytes': entry.file_size,
                    'compressedBytes': entry.compress_size,
                    'sha256': hashlib.sha256(archive.read(entry)).hexdigest(),
                })
    assert all(font['sha256'] != full_font for font in fonts), 'Unused full Mi Lan font still packaged'
    assert all(font['sha256'] != symbol_font for font in fonts), 'Legacy SF symbol font still packaged'
    assert sum(font['bytes'] for font in fonts) < 1_000_000, 'Unexpected bundled font size regression'
    return {'apk': str(apk.resolve()), 'apkBytes': apk.stat().st_size, 'fonts': fonts}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apk', required=True, type=Path)
    parser.add_argument('--baseline', type=Path)
    parser.add_argument('--report', type=Path)
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    report = inspect(args.apk, root)
    if args.baseline:
        report['baseline'] = str(args.baseline.resolve())
        report['baselineBytes'] = args.baseline.stat().st_size
        report['savedBytes'] = report['baselineBytes'] - report['apkBytes']
        report['savedPercent'] = round(100 * report['savedBytes'] / report['baselineBytes'], 2)
        assert report['savedBytes'] > 10_000_000, 'Expected full-font reduction was not achieved'
    if args.report:
        args.report.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(json.dumps(report, ensure_ascii=False))


if __name__ == '__main__':
    main()
