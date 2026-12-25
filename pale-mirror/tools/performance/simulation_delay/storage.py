"""Disk budgets for managed performance captures and derived reports."""
import shutil

REPORT_BYTES = 512 << 20
FREE_RESERVE_BYTES = 64 << 30
METADATA_RESERVE_BYTES = 4 << 20


def writable_bytes(directory):
    return max(0, shutil.disk_usage(directory).free - FREE_RESERVE_BYTES)
