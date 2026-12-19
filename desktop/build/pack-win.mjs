// Builds the Windows installer (dist/SONATA-Setup-<version>.exe) from any OS, no Wine needed:
// 1. electron-builder lays out win-unpacked without touching the .exe,
// 2. resedit stamps the icon and version info into SONATA.exe,
// 3. electron-builder wraps the prepared folder in an NSIS installer.
import { build, Platform, Arch } from 'electron-builder';
import * as ResEdit from 'resedit';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
process.chdir(root);
const pkg = JSON.parse(fs.readFileSync('package.json', 'utf8'));
const targets = Platform.WINDOWS.createTarget(['dir'], Arch.x64);

console.log('· laying out win-unpacked');
await build({ targets, config: { ...pkg.build } });

const exe = path.join(root, 'dist', 'win-unpacked', pkg.build.executableName + '.exe');
console.log('· stamping icon + version into', path.basename(exe));
const data = fs.readFileSync(exe);
const res = ResEdit.NtExecutableResource.from(ResEdit.NtExecutable.from(data, { ignoreCert: true }));
const iconFile = ResEdit.Data.IconFile.from(fs.readFileSync(path.join(root, 'build', 'icon.ico')));
ResEdit.Resource.IconGroupEntry.replaceIconsForResource(res.entries, 1, 1033, iconFile.icons.map((i) => i.data));
const [vi] = ResEdit.Resource.VersionInfo.fromEntries(res.entries);
const [maj, min, pat] = pkg.version.split('.').map(Number);
vi.setFileVersion(maj, min, pat, 0, 1033);
vi.setProductVersion(maj, min, pat, 0, 1033);
vi.setStringValues({ lang: 1033, codepage: 1200 }, {
    FileDescription: 'SONATA desktop',
    ProductName: 'SONATA',
    CompanyName: 'SONATA',
    LegalCopyright: 'SONATA',
    OriginalFilename: pkg.build.executableName + '.exe',
    InternalName: 'SONATA',
});
vi.outputToResourceEntries(res.entries);
const exeOut = ResEdit.NtExecutable.from(data, { ignoreCert: true });
res.outputResource(exeOut);
fs.writeFileSync(exe, Buffer.from(exeOut.generate()));

console.log('· building the NSIS installer');
// electron-builder's own NSIS step needs Wine for its uninstaller; ours writes the uninstaller at
// install time instead, so the stock makensis that electron-builder downloads is all it takes.
const { execFileSync } = await import('node:child_process');
// the same NSIS bundle electron-builder uses, downloaded (and checksum-verified) into its cache
const { default: bin } = await import('app-builder-lib/out/binDownload.js');
const nsisRoot = await bin.getBinFromUrl('nsis-3.0.4.1', 'nsis-3.0.4.1.7z', '9877df902530f96357d13a7a31ae2b9df67f48b11ffc9a1700a7c961574ec5fa');
const makensis = process.platform === 'win32' ? path.join(nsisRoot, 'makensis.exe') : path.join(nsisRoot, process.platform === 'darwin' ? 'mac' : 'linux', 'makensis');
fs.chmodSync(makensis, 0o755);
const out = path.join(root, 'dist', `SONATA-Setup-${pkg.version}.exe`);
execFileSync(makensis, ['-V2', `-DVERSION=${pkg.version}`, `-DSRC=${path.join(root, 'dist', 'win-unpacked')}`, `-DOUT=${out}`, path.join(root, 'build', 'installer.nsi')], {
    stdio: 'inherit', env: { ...process.env, NSISDIR: nsisRoot }, cwd: path.join(root, 'build'),
});
console.log('✓', path.relative(root, out), (fs.statSync(out).size / 1e6).toFixed(1) + ' MB');
