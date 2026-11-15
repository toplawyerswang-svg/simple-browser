import sys

PATH = "/etc/nginx/conf.d/faxin.conf"

OLD = """    location /api/reminder/ {
        proxy_pass http://100.100.19.0:8900;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
    }"""

NEW = """    location /api/reminder/ {
        proxy_pass http://100.100.19.0:8900;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        # 手机端 /watch 长轮询最多挂起 110s，需大于该值
        proxy_read_timeout 180s;
        proxy_send_timeout 180s;
    }"""

with open(PATH, encoding="utf-8") as f:
    text = f.read()

if NEW in text:
    print("already patched")
elif OLD in text:
    with open(PATH, "w", encoding="utf-8") as f:
        f.write(text.replace(OLD, NEW))
    print("patched")
else:
    print("reminder location block not found", file=sys.stderr)
    sys.exit(1)