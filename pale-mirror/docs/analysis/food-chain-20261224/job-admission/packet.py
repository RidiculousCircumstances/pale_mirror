import os,json,pathlib
root=next((pathlib.Path(os.environ['z'])/'clearwater-choice/source').glob('choice-*'))
def read(n):return json.load(open(root/(n+'.json')))
q=read('input-1');a=q['query']['alternatives'][0];p=a['production'];b=p['basis']
