import requests,bs4,re
u="https://wolt.com/ru/kaz/almaty/venue/toimart-rozybakiev/items/menucategory-192"
r=requests.get(u,timeout=30)
print('RESULT',r.status_code,r.url,len(r.content))
s=bs4.BeautifulSoup(r.content,'html.parser')
import json
print([(a['href'].split('/')[-1],a.text) for a in s.select('a[href*="menucategory-19"],a[href*="menucategory-18"]')][:17])
j=json.loads(max(s.select('script[type="application/json"]'),key=lambda x:len(x.text)).string)
seen=set()
def walk(o,path):
 if isinstance(o,dict):
  if 'price' in o and 'price' not in seen:
   seen.add('price')
   print('PRICE',path,str(o)[:1900])
  for k,v in o.items():
   if type(v)==list and len(v)>25 and k not in seen:
    seen.add(k)
    print(path,k,len(v),str(v[0])[:200])
   walk(v,path+'/'+k)
 if type(o)==list:
  for v in o:walk(v,path+'[]')
walk(j,'')
print(str(max(s.select('script[type="application/json"]'),key=lambda x:len(x.text)))[:280])

u='https://instashop.kz/ru/almaty/stores/toimart_kunaeva/viski-burbon-ad3ae8d23fb9'
r=requests.get(u,timeout=20)
print('cats',list(dict.fromkeys(re.findall(r'[a-z-]+-[0-9a-f]{12}',r.text)))[:80])
s=bs4.BeautifulSoup(r.content,'html.parser')
print('cards',len(s.select('div.gradient-card')),len(s.select('a[href*="/product/"]')),[(x.text[:140]) for x in s.select("div.gradient-card")][:6])