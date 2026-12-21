import sys,pathlib
f=pathlib.Path(sys.argv[1])
s=f.read_text()
s=s.replace('var trial = tryRoot(state, history, goal, n);','''RootAttempt trial;
                        int cap = Integer.getInteger("probeCap",0);
                        if(cap>0) budget.floor=Math.max(0,budget.remaining-cap);
                        try { trial=tryRoot(state, history, goal, n); }
                        catch(ShareExhausted deferred) { budget.sampleTruncated=true; probeCursor++; return false; }
                        finally {budget.floor=0;}''')
s=s.replace('probes = BatchQuantityProbes.ascending(upper);','''probes = BatchQuantityProbes.ascending(upper);
                    if(Boolean.getBoolean("refine") && upper>8) {
                        var points=new LinkedHashSet<Long>();
                        for(long n=1;n<=4;n++)points.add(n);
                        for(long n=8;n<=upper && n<=128;n*=2){
                            points.add(n); if(n+n/2<=upper)points.add(n+n/2);
                        }
                        points.addAll(probes); probes=points.stream().limit(32).toList();
                    }''')
pathlib.Path('trial',f.name).write_text(s)
