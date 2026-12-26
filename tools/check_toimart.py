import requests,bs4
u='https://instashop.kz/ru/almaty/stores/toimart_kunaeva/alkogol-534883a619fa'
r=requests.get('https://instashop.kz/robots.txt',timeout=15)
print(r.status_code,r.text[:1200])
r=requests.get(u,timeout=20)
print(r.status_code,r.url,len(r.content))
s=bs4.BeautifulSoup(r.content,'html.parser')
print(s.title,[(x.get('id'),x.get('type'),len(x.text)) for x in s.select('script')][:15])
print([(a.get('href'),a.get_text(strip=True)[:32]) for a in s.select('a[href]') if 'viski' in a['href'] or 'page=' in a['href']][:12])
print([str(x)[:350] for x in s.select('form')][:3])
import re
print('categories',list(dict.fromkeys(re.findall(r'[a-z-]+-[0-9a-f]{12}\\b',r.text)))[:65])
print([(x.get('type'),x.text[:550]) for x in s.select('script[type="application/ld+json"]')][:3])
print([(i.get("alt","")[:33]) for i in s.select("img")][:8])
for x in s.select('img[alt*="₸"]')[:1]:
 for p in x.parents:
    if len(str(p))>9000: break
    card=p
 print(str(card)[:3100])
print(requests.get('https://wolt.com/robots.txt', timeout=15).text[:800])