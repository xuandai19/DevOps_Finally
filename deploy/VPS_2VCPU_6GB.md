# Cau hinh VPS 2 vCPU / 6 GB / 40 GB

Profile nay phu hop demo/bao ve do an voi luu luong thap, khong phai production
co tai cao. PostgreSQL van phai nam tren VPS DB rieng theo kien truc hien tai;
neu dua PostgreSQL vao cung VPS app thi 6 GB RAM se khong du an toan.

## Ngan sach tai nguyen

| Nhom | Gioi han RAM Compose | Ghi chu |
|---|---:|---|
| 7 Java service + RabbitMQ | 3,008 MiB | Heap JVM toi da 60% memory container |
| Prometheus, Grafana, exporters, EFK | 1,792 MiB | Khong bat cAdvisor mac dinh |
| He dieu hanh, Docker, page cache | ~1,200 MiB | Du phong de tranh OOM host |
| Tong container | 4,800 MiB | Nho hon 6 GiB RAM |

CPU limit cua cac container la gioi han theo tung container va co the tranh chap
luc khoi dong. VPS 2 vCPU phu hop luong demo/nhom nho; khong nen chay load test
hoac bat cAdvisor tru khi can demo dashboard container.

Disk duoc bao ve boi JSON log `5m x 2` moi container, Prometheus toi da 512 MB
va 7 ngay, Elasticsearch xoa log sau 7 ngay. `deploy.sh` cung xoa image Docker
khong con duoc container su dung sau moi release thanh cong. Can duy tri it nhat
8 GiB trong truoc lan deploy dau tien (image, volume va rollback cache).

## Chuan bi tren VPS app

```bash
sudo sysctl -w vm.max_map_count=262144
echo 'vm.max_map_count=262144' | sudo tee /etc/sysctl.d/99-hospital.conf
sudo sysctl --system

cd /opt/hospital
cp .env.vps.example .env
chmod 600 .env
# Dien tat ca CHANGE_ME trong .env, sau do:
./deploy/check-vps-capacity.sh
```

Khong bat `COMPOSE_PROFILES=cadvisor` tren profile nay. Trien khai bang CI/CD
nhu binh thuong; `deploy.sh` tu dong chay capacity preflight truoc khi pull image.
De xem su dung thuc te sau deploy:

```bash
docker stats --no-stream
docker system df
df -h /var/lib/docker
```
