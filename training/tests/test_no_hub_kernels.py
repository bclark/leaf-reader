"""Importing leaf_training must turn off transformers' run-time kernel downloads."""
import os
import subprocess
import sys

TRAINING = os.path.join(os.path.dirname(__file__), "..")


def test_importing_the_package_disables_hub_kernels():
    env = {k: v for k, v in os.environ.items() if k != "USE_HUB_KERNELS"}
    out = subprocess.run(
        [sys.executable, "-c", "import os, leaf_training; print(os.environ['USE_HUB_KERNELS'])"],
        cwd=TRAINING, env=env, capture_output=True, text=True, check=True,
    )
    assert out.stdout.strip() == "NO"
