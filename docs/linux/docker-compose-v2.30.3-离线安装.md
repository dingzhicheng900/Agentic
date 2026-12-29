# Docker 与 Docker Compose v2.30.3 离线安装（Ubuntu）

适用场景：目标机为**纯内网**的 Ubuntu（验证环境：Ubuntu 22.04 虚拟机），无法访问外网。

思路：在有网的宿主机上下载好文件 → 传入内网机 → 纯本地安装。Docker 引擎不用 apt 离线包（依赖链太长），改用官方**静态二进制包**，解压即用、零依赖；Compose V2 本身就是单二进制文件。

## 1. 下载清单（在有网的 Windows 宿主机上）

| 文件 | 地址 | 说明 |
| --- | --- | --- |
| Docker 引擎静态包 | `https://download.docker.com/linux/static/stable/x86_64/` 目录下挑 `docker-29.x.x.tgz`（如 29.1.3） | 含 dockerd、docker、containerd、runc 等全部二进制 |
| Compose v2.30.3 | `https://github.com/docker/compose/releases/download/v2.30.3/docker-compose-linux-x86_64` | 指定版本，替换版本号可装其他版本 |

宿主机访问 GitHub 需走本地代理（如 `127.0.0.1:7897`），浏览器直接下载即可。

## 2. 传入内网机器

按可行性依次尝试：

- **scp**（目标机装了 SSH 即可，内网主机互访不受"无外网"影响）：

  ```powershell
  scp .\docker-29.1.3.tgz .\docker-compose-linux-x86_64 用户名@目标机IP:/home/用户名/
  ```

- **VirtualBox 共享文件夹 / 拖拽**：需先装增强功能。
- **USB 盘挂给虚拟机**：VirtualBox 菜单 设备 → USB 勾选 U 盘，无需网络和增强功能。

## 3. 安装步骤（目标机）

```bash
# 引擎：解压 + 拷贝静态二进制
tar -xzf docker-29.1.3.tgz
sudo cp docker/* /usr/local/bin/

# 手写 systemd 服务（静态包不带 unit 文件）
sudo tee /etc/systemd/system/docker.service > /dev/null <<'EOF'
[Unit]
Description=Docker Application Container Engine
After=network.target

[Service]
ExecStart=/usr/local/bin/dockerd
Restart=always
RestartSec=10
Delegate=yes
KillMode=process
LimitNOFILE=infinity

[Install]
WantedBy=multi-user.target
EOF

sudo systemctl daemon-reload
sudo systemctl enable --now docker

# Compose：装成 CLI 插件
sudo mkdir -p /usr/local/lib/docker/cli-plugins
sudo install docker-compose-linux-x86_64 /usr/local/lib/docker/cli-plugins/docker-compose

# 免 sudo 使用 docker（重新登录终端生效）
sudo usermod -aG docker $USER

# 验证
docker -v                  # Docker version 29.x.x
docker compose version     # Docker Compose version v2.30.3
docker info                # 引擎运行正常，无报错
```

说明：

- 静态包里自带 `containerd`/`runc`，`dockerd` 启动时自动拉起，不用单独配置。
- Compose V2 命令写法是 `docker compose`（空格），不是 V1 的 `docker-compose`（连字符）。
- 升级或换版本：重复上述步骤，用新版本文件覆盖即可。

## 4. 纯内网环境注意事项

- **镜像无法 pull**：在有网机器上导出，再传入内网机导入。

  ```bash
  # 有网机器
  docker pull nginx:1.27 && docker save -o nginx.tar nginx:1.27
  # 内网机
  docker load -i nginx.tar
  ```

- **静态包不含 iptables**：先执行 `which iptables` 检查。若缺失，容器默认 bridge 网络会起不来，需同样离线补 iptables 的 deb 包，或临时用 `--network=host` 绕过。
