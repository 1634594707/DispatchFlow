from __future__ import annotations
import argparse
import re
import sys
from pathlib import Path
ROOT = Path(__file__).resolve().parents[2]
BACK = ROOT / 'back'
MODULES = {p.name: p for p in BACK.iterdir() if (p / 'src' / 'main' / 'java').is_dir()}
PREFIXES = {
    'fsd-admin-api': 'com.fsd.admin',
    'fsd-bootstrap': 'com.fsd.bootstrap',
    'fsd-common': 'com.fsd.common',
    'fsd-dispatch': 'com.fsd.dispatch',
    'fsd-order': 'com.fsd.order',
    'fsd-vehicle': 'com.fsd.vehicle',
}
FORBIDDEN = {
    'fsd-common': set(MODULES) - {'fsd-common'},
    'fsd-order': {'fsd-dispatch', 'fsd-vehicle', 'fsd-admin-api', 'fsd-bootstrap'},
    'fsd-vehicle': {'fsd-dispatch', 'fsd-order', 'fsd-admin-api', 'fsd-bootstrap'},
    'fsd-dispatch': {'fsd-admin-api', 'fsd-bootstrap'},
    'fsd-admin-api': {'fsd-bootstrap'},
}
def imports(module: str) -> set[str]:
    found: set[str] = set()
    for source in (MODULES[module] / 'src' / 'main' / 'java').rglob('*.java'):
        text = source.read_text(encoding='utf-8', errors='ignore')
        for other, prefix in PREFIXES.items():
            if other != module and re.search(rf'\bimport\s+{re.escape(prefix)}\.', text):
                found.add(other)
    return found
def persistence_imports(module: str) -> list[tuple[str, str]]:
    found = []
    for source in (MODULES[module] / 'src' / 'main' / 'java').rglob('*.java'):
        for line in source.read_text(encoding='utf-8', errors='ignore').splitlines():
            match = re.match(r'\s*import\s+(com\.fsd\.(?:order|vehicle|dispatch)\.(?:entity|mapper)\.[^;]+);', line)
            if match:
                found.append((str(source.relative_to(ROOT)), match.group(1)))
    return found
def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument('--strict', action='store_true')
    parser.add_argument('--details', action='store_true')
    args = parser.parse_args()
    violations = []
    persistence_violations = []
    print('Backend module dependency matrix')
    for module in sorted(MODULES):
        deps = sorted(imports(module))
        print(f"- {module}: {', '.join(deps) if deps else 'none'}")
        for dependency in deps:
            if dependency in FORBIDDEN.get(module, set()):
                violations.append((module, dependency))
        if module == 'fsd-admin-api':
            persistence_violations.extend(persistence_imports(module))
    if violations:
        print('\nHard boundary violations:')
        for module, dependency in violations:
            print(f'- {module} -> {dependency}')
        return 1 if args.strict else 0
    if persistence_violations:
        print('\nAdmin API direct persistence imports:')
        print(f'- {len(persistence_violations)} imports across {len({source for source, _ in persistence_violations})} files')
        if args.details:
            for source, imported in persistence_violations:
                print(f'- {source}: {imported}')
        else:
            for source in sorted({source for source, _ in persistence_violations})[:5]:
                print(f'- {source}')
        return 1 if args.strict else 0
    print('\nNo hard boundary violations found.')
    return 0
if __name__ == '__main__':
    sys.exit(main())
