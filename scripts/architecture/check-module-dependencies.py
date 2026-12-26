from __future__ import annotations

import argparse
import re
import sys
import xml.etree.ElementTree as ET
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

PERSISTENCE = re.compile(r'\bcom\.fsd\.(?:order|vehicle|dispatch|admin)\.(?:entity|mapper)\.[\w.*]+')
IMPLEMENTATION = re.compile(r'\bcom\.fsd\.(?:order|vehicle|dispatch|admin)\.service\.impl\.[\w.*]+')
JAVA_IMPORT = re.compile(r'\bimport\s+(?:static\s+)?([\w.*]+)\s*;')
TABLE_NAME = re.compile(r'@TableName\s*\(\s*(?:value\s*=\s*)?"(\w+)"')
SQL_TABLE = re.compile(
    r'\b(?:from|join|update|into|truncate\s+table|alter\s+table|drop\s+table)\s+'
    r'(?:[`"]?\w+[`"]?\s*\.\s*)?[`"]?(t_\w+)\b', re.I)
# Ignore references in documentation, comments, quoted strings and Java text blocks.
NON_CODE = re.compile(r'""".*?"""|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|//[^\n]*|/\*.*?\*/', re.S)


def maven_dependencies(module: str) -> set[str]:
    pom = ET.parse(MODULES[module] / 'pom.xml')
    ns = {'m': 'http://maven.apache.org/POM/4.0.0'}
    return {
        dep.findtext('m:artifactId', namespaces=ns)
        for dep in pom.findall('m:dependencies/m:dependency', ns)
        if dep.findtext('m:groupId', namespaces=ns) == 'com.fsd'
    } & MODULES.keys()


def table_owners() -> dict[str, str]:
    owners = {}
    for module, root in MODULES.items():
        for entity in (root / 'src/main/java').rglob('*Entity.java'):
            for name in TABLE_NAME.findall(entity.read_text(encoding='utf-8')):
                table = name.lower()
                if table in owners and owners[table] != module:
                    raise ValueError(f'{table} mapped by both {owners[table]} and {module}')
                owners[table] = module
    return owners


def source_references(source: Path) -> tuple[str, str]:
    if source.suffix == '.xml':
        mapper = ET.parse(source).getroot()
        # Includes, namespaces and result types also establish module dependencies.
        attributes = ' '.join(value for node in mapper.iter() for value in node.attrib.values())
        return attributes, ' '.join(mapper.itertext())
    contents = source.read_text(encoding='utf-8')
    literals = (token.strip('"') for token in NON_CODE.findall(contents) if token.startswith('"'))
    return NON_CODE.sub(' ', contents), ' '.join(literals)


def scan(module: str, owners: dict[str, str]) -> tuple[set[str], list[tuple[str, str]], list[tuple[str, str]]]:
    base = MODULES[module] / 'src' / 'main' / 'java'
    mapper_dir = base.parent / 'resources' / 'mapper'
    dependencies = set()
    persistence = []
    violations = []
    for source in sorted(base.rglob('*.java')) + sorted(mapper_dir.rglob('*.xml')):
        code, sql = source_references(source)
        path = source.relative_to(ROOT).as_posix()
        for table in set(SQL_TABLE.findall(sql.lower())):
            owner = owners.get(table)
            if owner and owner != module:
                violations.append((path, f'{table} (SQL, owned by {owner})'))
        for other, prefix in PREFIXES.items():
            if other != module and re.search(rf'\b{re.escape(prefix)}\.', code):
                dependencies.add(other)
                if source.suffix == '.xml' and other != 'fsd-common':
                    # Shared queries use public read projections, never another mapper's namespace.
                    if module != 'fsd-dispatch' or re.search(rf'\b{re.escape(prefix)}\.(?!read\.)', code):
                        violations.append((path, f'cross-module XML reference to {other}'))
        own = PREFIXES[module] + '.'
        for name in set(IMPLEMENTATION.findall(code)):
            if not name.startswith(own):
                violations.append((path, name))

        if source.suffix == '.java' and module == 'fsd-admin-api' and 'com.baomidou.mybatisplus.' in code:
            admin_path = source.relative_to(base).as_posix().removeprefix('com/fsd/admin/')
            # Only the admin module's own persistence code needs MyBatis-Plus.
            if admin_path.startswith('controller/') or (
                admin_path.startswith(('scheduler/', 'service/')) and 'com.fsd.admin.mapper.' not in code
            ):
                violations.append((path, 'com.baomidou.mybatisplus'))

        for name in JAVA_IMPORT.findall(code):
            if name.startswith(own) or not PERSISTENCE.fullmatch(name):
                continue
            persistence.append((path, name))
            violations.append((path, name))

        # Check inline qualified names and MyBatis XML attributes too.
        for name in set(PERSISTENCE.findall(JAVA_IMPORT.sub(' ', code))):
            if not name.startswith(own):
                violations.append((path, name))
    return dependencies, persistence, violations


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument('--check-layers', '--strict', action='store_true',
                        help='reject forbidden module, implementation and persistence dependencies')
    parser.add_argument('--details', action='store_true')
    args = parser.parse_args()
    violations = []
    inventory = {}
    owners = table_owners()
    print('Backend module dependency matrix (Java, MyBatis XML and direct Maven dependencies)')
    for module in sorted(MODULES):
        references, persistence, forbidden = scan(module, owners)
        declared = maven_dependencies(module)
        dependencies = declared | references
        print(f"- {module}: {', '.join(sorted(dependencies)) or 'none'}")
        if declared - references:
            print(f"  Maven only: {', '.join(sorted(declared - references))}")
        if references - declared:
            print(f"  Source only: {', '.join(sorted(references - declared))}")
        for dependency in dependencies & FORBIDDEN.get(module, set()):
            violations.append((module, dependency))
        violations.extend(forbidden)
        if persistence:
            inventory[module] = persistence

    for module, entries in inventory.items():
        files = sorted({source for source, _ in entries})
        print(f'\n{module} direct cross-module persistence imports:')
        print(f'- {len(entries)} imports across {len(files)} files')
        if args.details:
            for source, imported in entries:
                print(f'- {source}: {imported}')
        else:
            for source in files[:5]:
                print(f'- {source}')

    if violations:
        print('\nLayer violations:')
        for source, dependency in sorted(violations):
            print(f'- {source} -> {dependency}')
        return 1 if args.check_layers else 0
    print('\nModule direction and layer checks passed.')
    return 0


if __name__ == '__main__':
    sys.exit(main())
