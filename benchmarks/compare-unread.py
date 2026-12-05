import subprocess,json,time,shutil
from pathlib import Path
import argparse,os
parser=argparse.ArgumentParser(description="Offline fixture-only Chat unread comparison")
parser.add_argument('--baseline-apk',type=Path,required=True)
parser.add_argument('--prototype-apk',type=Path,required=True)
parser.add_argument('--test-apk',type=Path,required=True)
parser.add_argument('--serial',required=True)
parser.add_argument('--output',type=Path,required=True)
args=parser.parse_args()
adb=str(Path(os.environ['ANDROID_HOME'])/'platform-tools/adb')
base=[adb,'-s',args.serial]
runner='nl.tader.pocketoffice.fixture.test/nl.tader.suite.ChatProfileRunner'
original=args.baseline_apk;prototype=args.prototype_apk;test=args.test_apk
out=args.output;out.mkdir(parents=True,exist_ok=True)
def instrument(**args):
 cmd=base+['shell','am','instrument','-w']
 for k,v in args.items():cmd+=['-e',k,str(v)]
 raw=subprocess.check_output(cmd+[runner],text=True,timeout=600)
 if 'INSTRUMENTATION_CODE: -1' not in raw or 'INSTRUMENTATION_RESULT: error=' in raw:raise RuntimeError(raw)
 value=next(line.split('result=',1)[1]for line in raw.splitlines()if line.startswith('INSTRUMENTATION_RESULT: result='))
 return raw,json.loads(value)if value.startswith('{')else value
for variant,apk in [('baseline',original),('prototype',prototype)]:
 subprocess.run(base+['install','--no-incremental','-r',str(apk)],check=True)
 subprocess.run(base+['install','--no-incremental','-r',str(test)],check=True)
 for size,count,rows in [('small',25,100),('large',100,5000)]:
  raw,_=instrument(cleanup='true');(out/f'{variant}-{size}-cleanup.txt').write_text(raw)
  print('Measuring',variant,size,flush=True)
  raw,result=instrument(conversations=count,rows=rows,repeats=30)
  (out/f'{variant}-{size}.txt').write_text(raw);(out/f'{variant}-{size}.json').write_text(json.dumps(result,indent=2))
  print('Completed',variant,size,len(result['samples']),'samples',flush=True)
print('Comparison complete',flush=True)
