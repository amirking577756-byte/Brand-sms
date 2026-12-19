# Brand SMS Support — backend + support console

Alag project hai (main panel se alag deploy hota hai). Android app (**Brand SMS Support**) isi backend se baat karti hai,
aur aapki support team browser mein **/admin/** (console) se reply karti hai.

## 1) Deploy (main panel jaisa hi)
1. Ye poora folder naye hosting project par upload karo (alag domain/subdomain, jaise `support.brandsmspanel.com`, HTTPS ke saath).
2. Environment variables set karo (ya `.env` file mein):
   * `ADMIN_LOGIN=admin`
   * `ADMIN_PASSWORD=<kam az kam 8 characters, strong>`
   * `TRUST_PROXY_HEADERS=1` (agar Cloudflare/proxy ke peeche ho, warna 0)
3. Start command: `sh start.sh` (port `PORT` env se, default 8080). Pehli start par admin ban jata hai.
4. Console kholo: `https://YOUR-DOMAIN/admin/` → admin login → **Agents** button se support staff add karo.
5. **Backup**: sirf `data/` folder (isme `support.sqlite` aur `uploads/` photos hain). Naye zip upload karte waqt `data/` ko mat chhedo.

Docker chahiye ho to: `docker build -t brand-support . && docker run -d -p 8080:8080 -v support-data:/app/data -e ADMIN_LOGIN=admin -e ADMIN_PASSWORD=... brand-support`

## 2) Android app
* `AI_STUDIO_PROMPT.md` ka poora text AI Studio mein paste karo (API spec uske andar already hai).
* App mein `BASE_URL` = aapka support domain.
* Push notifications ke liye Firebase project banao → Android app `com.brandsms.support` → `google-services.json` app mein daalo →
  Firebase Console → Project settings → Service accounts → **Generate new private key** → JSON file server par rakho aur `FCM_SERVICE_ACCOUNT=/path/file.json` set karo.
  Bina FCM ke chat chalti hai, bas app band hone par notification nahi aati.

## 3) Kaise kaam karta hai
* User app mein naam + phone + password se account banata hai (optional: panel username, taake support pehchan sake).
* Har user ki support ke saath **ek hi chat** hoti hai. Text + photo, ✓ sent / ✓✓ delivered / ✓✓ blue read, typing indicator.
* Support console: inbox (unread/open/closed/search), reply, photo, quick replies ⚡, chat close/reopen, user block, agents management, nayi message par awaaz + tab title count.
* User ka naya message aate hi closed chat dobara open ho jati hai.

## 4) Security
bcrypt passwords, random session tokens (database mein sirf hash), login brute-force limit, IP rate limit, send limit (40/min), sirf asli images (content check) 6 MB tak, photos sirf chat ke user aur staff dekh sakte hain, blocked user ke sessions kat jate hain.

## 5) Limits (sach)
Ye built-in PHP server par chalta hai (12 workers) aur app har 2 second poll karti hai: aaram se kuch sau users ek waqt par. Isse zyada ho to `PHP_CLI_SERVER_WORKERS` badhao ya nginx + php-fpm par le jao (API waisi hi rehti hai).
