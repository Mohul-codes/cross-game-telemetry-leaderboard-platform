data "aws_ssm_parameter" "al2023_ami" {
  name = "/aws/service/ami-amazon-linux-latest/al2023-ami-kernel-default-x86_64"
}

resource "aws_eip" "platform" {
  domain = "vpc"

  tags = {
    Name = "${local.name_prefix}-eip"
  }
}

resource "aws_instance" "platform" {
  ami                         = data.aws_ssm_parameter.al2023_ami.value
  instance_type               = var.instance_type
  subnet_id                   = aws_subnet.public.id
  vpc_security_group_ids      = [aws_security_group.ec2_host.id]
  iam_instance_profile        = aws_iam_instance_profile.ec2_host.name
  associate_public_ip_address = true

  metadata_options {
    http_endpoint               = "enabled"
    http_tokens                 = "required"
    http_put_response_hop_limit = 1
  }

  root_block_device {
    volume_size = var.root_volume_size_gb
    volume_type = "gp3"
    encrypted   = true
  }

  user_data = <<-EOF
    #!/usr/bin/env bash
    set -euo pipefail
    dnf update -y
    dnf install -y docker jq awscli
    systemctl enable --now docker

    mkdir -p /usr/local/lib/docker/cli-plugins
    curl -sSL "https://github.com/docker/compose/releases/download/v2.32.4/docker-compose-linux-x86_64" \
      -o /usr/local/lib/docker/cli-plugins/docker-compose
    chmod +x /usr/local/lib/docker/cli-plugins/docker-compose

    # Mount persistent EBS data volume at /var/lib/telemetry-data
    DATA_DEV=""
    for dev in /dev/nvme1n1 /dev/xvdf; do
      if [[ -b "$dev" ]]; then DATA_DEV="$dev"; break; fi
    done
    if [[ -n "$DATA_DEV" ]]; then
      if ! blkid "$DATA_DEV" >/dev/null 2>&1; then
        mkfs -t xfs "$DATA_DEV"
      fi
      mkdir -p /var/lib/telemetry-data
      mount "$DATA_DEV" /var/lib/telemetry-data
      echo "$DATA_DEV /var/lib/telemetry-data xfs defaults,nofail 0 2" >> /etc/fstab
    fi

    mkdir -p /opt/telemetry/keys /opt/telemetry/infra
    chmod 700 /opt/telemetry/keys
  EOF

  tags = {
    Name = "${local.name_prefix}-ec2"
  }
}

resource "aws_eip_association" "platform" {
  instance_id   = aws_instance.platform.id
  allocation_id = aws_eip.platform.id
}
