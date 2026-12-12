#!/usr/bin/env python3
"""Source-level JUnit method identity review; this does not consume test XML."""
from collections import Counter
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess


def mask_comments_and_literals(text):
    """Preserve positions/newlines and backtick identifiers; mask Kotlin literals/comments."""
    out = list(text)
    i = 0
    n = len(text)
    while i < n:
        start = i
        if text.startswith('//', i):
            j = text.find('\n', i)
            i = n if j < 0 else j
        elif text.startswith('/*', i):
            i += 2
            depth = 1
            while i < n and depth:
                if text.startswith('/*', i):
                    depth += 1
                    i += 2
                elif text.startswith('*/', i):
                    depth -= 1
                    i += 2
                else:
                    i += 1
        elif text.startswith('"""', i):
            j = text.find('"""', i + 3)
            i = n if j < 0 else j + 3
        elif text[i] in ('"', "'"):
            quote = text[i]
            i += 1
            while i < n:
                if text[i] == '\\':
                    i += 2
                elif text[i] == quote:
                    i += 1
                    break
                else:
                    i += 1
        else:
            i += 1
            continue
        for j in range(start, min(i, n)):
            if out[j] != '\n':
                out[j] = ' '
    return ''.join(out)


FUN = re.compile(r'\bfun\s+(`[^`]+`|[A-Za-z_][A-Za-z_0-9]*)\s*\(')
TEST = re.compile(r'@(?:org\.junit\.)?Test\b(?:\s*\([^)]*\))?')


def methods(text):
    clean = mask_comments_and_literals(text)
    annotations = list(TEST.finditer(clean))
    found = []
    unmatched = []
    for index, annotation in enumerate(annotations):
        stop = annotations[index + 1].start() if index + 1 < len(annotations) else len(clean)
        match = FUN.search(clean, annotation.end(), stop)
        if match is None:
            unmatched.append(clean.count('\n', 0, annotation.start()) + 1)
        else:
            found.append({
                'method': match.group(1).strip('`'),
                'annotation_line': clean.count('\n', 0, annotation.start()) + 1,
                'method_line': clean.count('\n', 0, match.start()) + 1,
            })
    return {
        'test_methods': found,
        'unmatched_annotation_lines': unmatched,
        'test_annotation_count': len(annotations),
        'ignore_annotation_count': len(re.findall(r'@(?:org\.junit\.)?Ignore\b', clean)),
        'all_named_function_count': len(list(FUN.finditer(clean))),
    }


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--repo', default='/workspace/scratch/c230fc83bfd0/aate_9465')
    parser.add_argument('--baseline', default='f08f4a02466ffa306dc793c0b90671837f9abeec')
    parser.add_argument('--output', default='/workspace/scratch/c230fc83bfd0/analysis_9465_semantics/final_historical_test_identity_review.json')
    args = parser.parse_args()
    repo = Path(args.repo)
    def git(*parts):
        return subprocess.check_output(['git', *parts], cwd=repo)
    scope = 'lifecycle_apk/app/src/test'
    changes = {}
    for line in git('diff', '--name-status', '--no-renames', args.baseline, '--', scope).decode().splitlines():
        status, path = line.split('\t', 1)
        if path.endswith('.kt'):
            changes[path] = status
    for path in git('ls-files', '--others', '--exclude-standard', '--', scope).decode().splitlines():
        if path.endswith('.kt'):
            changes[path] = 'UNTRACKED_ADDITION'
    files = []
    new_files = []
    blockers = []
    for path, status in sorted(changes.items()):
        current_bytes = (repo / path).read_bytes() if (repo / path).exists() else b''
        current = methods(current_bytes.decode())
        if status in ('A', 'UNTRACKED_ADDITION'):
            new_files.append({'path': path, 'status': status, 'sha256': hashlib.sha256(current_bytes).hexdigest(), **current})
            if current['unmatched_annotation_lines']:
                blockers.append({'path': path, 'type': 'unmatched_new_test_annotation'})
            continue
        baseline_bytes = git('show', args.baseline + ':' + path)
        baseline = methods(baseline_bytes.decode())
        old = Counter(x['method'] for x in baseline['test_methods'])
        new = Counter(x['method'] for x in current['test_methods'])
        removed = sorted((old - new).elements())
        added = sorted((new - old).elements())
        more_ignored = max(0, current['ignore_annotation_count'] - baseline['ignore_annotation_count'])
        row = {
            'path': path, 'status': status,
            'baseline_sha256': hashlib.sha256(baseline_bytes).hexdigest(),
            'current_sha256': hashlib.sha256(current_bytes).hexdigest(),
            'baseline': baseline, 'current': current,
            'removed_or_renamed_test_identities': removed,
            'added_test_identities': added,
            'new_ignore_annotation_count': more_ignored,
        }
        files.append(row)
        if removed or more_ignored or baseline['unmatched_annotation_lines'] or current['unmatched_annotation_lines']:
            blockers.append({'path': path, 'removed_or_renamed': removed, 'new_ignore_count': more_ignored,
                             'unmatched_baseline': baseline['unmatched_annotation_lines'],
                             'unmatched_current': current['unmatched_annotation_lines']})
    counts = {
        'modified_tracked_test_files': len(files),
        'baseline_junit_test_methods': sum(len(f['baseline']['test_methods']) for f in files),
        'current_junit_test_methods': sum(len(f['current']['test_methods']) for f in files),
        'removed_or_renamed_methods': sum(len(f['removed_or_renamed_test_identities']) for f in files),
        'added_methods_in_existing_files': sum(len(f['added_test_identities']) for f in files),
        'new_ignore_annotations': sum(f['new_ignore_annotation_count'] for f in files),
        'unmatched_annotations': sum(len(f[version]['unmatched_annotation_lines']) for f in files for version in ('baseline', 'current')),
        'baseline_all_named_functions_in_modified_files': sum(f['baseline']['all_named_function_count'] for f in files),
        'current_all_named_functions_in_modified_files': sum(f['current']['all_named_function_count'] for f in files),
        'new_test_files': len(new_files),
        'new_junit_methods': sum(len(f['test_methods']) for f in new_files),
    }
    result = {
        'baseline_git_sha': args.baseline,
        'repo': str(repo),
        'scope': 'All working-tree changes from baseline under app/src/test plus untracked Kotlin additions; source-level identity comparison, not JUnit XML or proof of execution.',
        'matcher': {
            'script': str(Path(__file__).resolve()),
            'script_sha256': hashlib.sha256(Path(__file__).read_bytes()).hexdigest(),
            'discovery': 'git diff --name-status --no-renames BASELINE -- lifecycle_apk/app/src/test, plus git ls-files --others --exclude-standard',
            'lexing': 'Position-preserving masking of nested /* */ comments, // comments, triple/ordinary strings and character literals; backtick identifiers retained.',
            'annotation_pattern': TEST.pattern,
            'method_pattern': FUN.pattern,
            'binding': 'Each @Test annotation binds the following named function before the next @Test. Compare per-file method-name multisets. Preserve duplicates; unmatched annotations are blockers.',
            'limitations': 'Source signatures only. Does not validate JUnit discovery, assertions, execution XML, Android behavior or outcomes. Not a full Kotlin grammar/parser.',
        },
        'counts': counts,
        'files': files,
        'new_files': new_files,
        'blockers': blockers,
    }
    out = Path(args.output)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(result, indent=2) + '\n')
    print(json.dumps({'output': str(out), 'counts': counts, 'blockers': blockers}, indent=2))


if __name__ == '__main__':
    main()
