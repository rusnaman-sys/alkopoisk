import requests,bs4,re
u="https://wolt.com/ru/kaz/almaty/venue/toimart-rozybakiev/items/menucategory-192"
r=requests.get(u,timeout=30)
print('RESULT',r.status_code,r.url,len(r.content))
s=bs4.BeautifulSoup(r.content,'html.parser')
print(s.title,[(x.get('id'),x.get('type'),len(x.text)) for x in s.select('script') if len(x.text)>1000][:10])
print([(a.get('href').split('/')[-1],a.get_text(strip=True)[:35]) for a in s.select('a[href*="menucategory"]') if re.search("виск|водк|напит|вино|вин[ао]|пиво|ликер|вермут|текил|конья|алког|ром|шампан|настой|джин",a.text,re.I)][:50])
print('items',len(s.select('a[href*="itemid"]')))
for a in s.select('a[href*="itemid"]')[:1]:
 print(str(a)[:2500])
print([(a.get('href','')[-90:],a.text[:30]) for a in s.select('a[href]')[-12:]])
