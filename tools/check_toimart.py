import requests,bs4,re
u="https://wolt.com/ru/kaz/almaty/venue/toimart-rozybakiev/items/menucategory-192"
r=requests.get(u,timeout=30)
print('RESULT',r.status_code,r.url,len(r.content))
s=bs4.BeautifulSoup(r.content,'html.parser')
import json
print([(a['href'].split('/')[-1],a.text) for a in s.select('a[href*="menucategory-19"],a[href*="menucategory-18"]')][:17])
j=json.loads(s.select('script[type="application/json"]')[-1].string)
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
print(str(s.select('script[type="application/json"]')[-1])[:280])
