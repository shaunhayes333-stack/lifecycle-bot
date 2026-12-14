"""Bounded app failure excerpts for release startup diagnostics; never a pass/fail gate."""
import re


_THREADTIME = re.compile(r"^\d{2}-\d{2}\s+\S+\s+(\d+)\s+\d+\s+[VDIWEFA]\s+[^:]+:\s?(.*)$")
_APP_FAILURE = re.compile(
    r"Verifier rejected class com\.lifecyclebot[.$]|"
    r"(?<![A-Z_])SERVICE_BOOTSTRAP_FAILED_6516\b"
)
_DETAIL = re.compile(
    r"Verifier rejected|java\.lang\.VerifyError|SERVICE_BOOTSTRAP_FAILED_6516|"
    r"FATAL EXCEPTION|Process: com\.lifecyclebot\.aate\b|^\s*(?:at |Caused by:|Suppressed:)"
)


def failure_excerpt(text, max_chars=6000, max_lines=12):
    """Show the first AATE verifier/bootstrap/fatal failure and its stack prefix.

    Android system failures and interleaved processes are omitted. The caller
    retains its existing failure predicate, including failures with no excerpt.
    Long method signatures keep both ends so ART's register detail survives.
    """
    if max_chars <= 0 or max_lines <= 0:
        return ""
    lines = text.splitlines()
    parsed = []
    for line in lines:
        match = _THREADTIME.match(line)
        parsed.append((match.group(1), match.group(2)) if match else (None, line))
    for index, (pid, message) in enumerate(parsed):
        app_failure = bool(_APP_FAILURE.search(message))
        if not app_failure and "FATAL EXCEPTION" in message:
            app_failure = any(
                other_pid == pid and re.search(r"\bProcess: com\.lifecyclebot\.aate(?:,|\s|$)", other)
                for other_pid, other in parsed[index + 1:index + 25]
            )
        if not app_failure:
            continue
        selected, seen = [], set()
        for offset in range(index, min(index + 80, len(lines))):
            other_pid, other = parsed[offset]
            if other_pid != pid or (offset != index and not _DETAIL.search(other)) or other in seen:
                continue
            seen.add(other)
            line = lines[offset]
            limit = min(1600, max_chars)
            if len(line) > limit:
                marker = " ... [truncated] ... "
                if limit <= len(marker):
                    line = line[:limit]
                else:
                    remaining = limit - len(marker)
                    front = remaining // 2
                    line = line[:front] + marker + line[-(remaining - front):]
            selected.append(line)
            if len(selected) >= max_lines or sum(map(len, selected)) + len(selected) - 1 >= max_chars:
                break
        return "\n".join(selected)[:max_chars]
    return ""
