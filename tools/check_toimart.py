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
for x in s.find_all(string=lambda x:x and '₸' in x)[:1]:
 for p in x.parents:
    if len(str(p))>8000: break
    card=p
 print(str(card)[:2200])
