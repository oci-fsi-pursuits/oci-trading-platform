#!/usr/bin/env python3
"""Dynamic Ansible inventory from Terraform outputs.

Usage:
    ansible-playbook -i inventory/terraform-inventory.py site.yml

Reads the ansible_inventory output from Terraform state via `terraform output`.
"""
from __future__ import annotations

import json
import subprocess
import sys
import os


def get_terraform_output() -> dict:
    infra_dir = os.path.join(os.path.dirname(__file__), "..", "..", "infra")
    result = subprocess.run(
        ["terraform", "output", "-json", "ansible_inventory"],
        capture_output=True,
        text=True,
        cwd=infra_dir,
    )
    if result.returncode != 0:
        sys.stderr.write(f"terraform output failed: {result.stderr}\n")
        return {"_meta": {"hostvars": {}}}

    raw = json.loads(result.stdout)
    # Terraform wraps the jsonencode output in a string
    if isinstance(raw, str):
        return json.loads(raw)
    return raw


def main() -> None:
    if "--list" in sys.argv:
        inventory = get_terraform_output()
        # Add _meta for host vars
        meta_hostvars = {}
        for group_name, group_data in inventory.items():
            if group_name.startswith("_"):
                continue
            for host in group_data.get("hosts", []):
                meta_hostvars[host] = group_data.get("vars", {})
        inventory["_meta"] = {"hostvars": meta_hostvars}
        print(json.dumps(inventory, indent=2))
    elif "--host" in sys.argv:
        print(json.dumps({}))
    else:
        print(json.dumps({"_meta": {"hostvars": {}}}))


if __name__ == "__main__":
    main()
