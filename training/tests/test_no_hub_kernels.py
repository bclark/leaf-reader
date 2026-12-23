"""Importing leaf_training must turn off transformers' run-time kernel downloads, whatever the
environment it inherits."""
import os
import subprocess
import sys

import pytest

TRAINING = os.path.join(os.path.dirname(__file__), "..")
_PROBE = "import os, leaf_training; print(os.environ['USE_HUB_KERNELS'])"


def _import_with(value):
    """Imports the package in a fresh interpreter; value None leaves the variable unset."""
    env = {k: v for k, v in os.environ.items() if k != "USE_HUB_KERNELS"}
    if value is not None:
        env["USE_HUB_KERNELS"] = value
    out = subprocess.run([sys.executable, "-c", _PROBE], cwd=TRAINING, env=env,
                         capture_output=True, text=True, check=True)
    return out.stdout.strip()


@pytest.mark.parametrize("inherited", [None, "NO", "YES", "yes", "1", "true", ""])
def test_importing_the_package_forces_hub_kernels_off(inherited):
    assert _import_with(inherited) == "NO"


def test_init_file_has_no_byte_order_mark():
    with open(os.path.join(TRAINING, "leaf_training", "__init__.py"), "rb") as f:
        assert not f.read(3) == b"\xef\xbb\xbf"

