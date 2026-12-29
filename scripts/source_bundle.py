"""Build the corresponding source ZIP, including the fixed RHVoice source and model inputs."""
import io
import subprocess as sp
from zipfile import ZipFile, ZIP_DEFLATED

from voice import ROOT, REVISIONS, upstream

if sp.check_output(['git', 'status', '--porcelain'], cwd=ROOT).strip():
    raise SystemExit('Commit all changes first')
output = ROOT / 'out/WhoCalls-source.zip'
output.parent.mkdir(exist_ok=True)
tree = sp.check_output(['git', 'archive', '--format=zip', 'HEAD'], cwd=ROOT)
with ZipFile(output, 'w', compression=ZIP_DEFLATED) as archive:
    with ZipFile(io.BytesIO(tree)) as project:
        for entry in project.infolist():
            if not entry.is_dir():
                archive.writestr(entry, project.read(entry))
    for repo, rev in REVISIONS.items():
        with upstream(repo) as component:
            name = 'upstream/' + repo + '-' + rev + '.zip'
            source = io.BytesIO()
            with ZipFile(source, 'w', compression=ZIP_DEFLATED) as copy:
                for entry in component.infolist():
                    if not entry.is_dir():
                        copy.writestr(entry, component.read(entry))
            archive.writestr(name, source.getvalue())
print(output)
