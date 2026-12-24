#!/usr/bin/env python3
"""Run the actual FDG floor selector and complete risk decision before the APK build.

The checked-out Aate9507ExecutableFloorTest is compiled unchanged. Production
arithmetic is either compiled from its complete file or extracted verbatim at
strict declaration boundaries, including all of LiveRiskPolicy7807.decide.
Adapters below provide explicit service observations and diagnostic sinks only;
this is a controlled JVM regression, not Android, service or live-fill acceptance.
"""
from pathlib import Path
import argparse
import hashlib
import os
import re
import subprocess
import sys
import tempfile

SCRIPT_DIR = Path(__file__).resolve().parent
sys.path.insert(0, str(SCRIPT_DIR / "cortex-jvm"))
from extract_field_manual import extract as manual_extract


def run(apk_dir: Path, deps: Path, out: Path) -> None:
    src = apk_dir / "app/src/main/kotlin/com/lifecyclebot"
    generated = []
    def read(p): return (src/p).read_text(encoding='utf-8')
    def cut(s,a,b):
        if s.count(a)!=1: raise ValueError(f'Expected one production boundary: {a}')
        begin=s.index(a); end=s.index(b,begin)
        return s[begin:end]
    def const(s,name,indent=4):
        rows=re.findall(r'(?m)^'+r' '*indent+r'(?:private |internal )?const val '+re.escape(name)+r'[^\n]*$',s)
        if len(rows)!=1: raise ValueError(f'Expected one production constant: {name}')
        return rows[0]+'\n'
    def put(name,s):
        path=out/(name+'.kt')
        path.write_text(s, encoding='utf-8')
        generated.append(path)
    def obj(name,chunks,pkg='com.lifecyclebot.engine.truth',imports=''):
        put(name,'package '+pkg+'\n'+imports+'\nobject '+name+' {\n'+''.join(chunks)+'\n}\n')

    fdg=read('engine/FinalDecisionGate.kt')
    selector=cut(fdg,'    internal fun sealMinimum9507(','    private fun resolveExecutableSize7835(')
    print('Actual selector SHA256',hashlib.sha256(selector.encode()).hexdigest(),flush=True)
    obj('FinalDecisionGate',[selector],pkg='com.lifecyclebot.engine')
    risk=read('engine/truth/LiveRiskPolicy7807.kt')
    obj('LiveRiskPolicy7807',[
     cut(risk,'    const val LANE_SLOTS_8098 =','    /** Pure (V5.0.8094): [frac] capped'),
     cut(risk,'    fun dailyLossMultiplier(','    data class RouteAwareSpendCap7842('),
     cut(risk,'    fun roundTripCostPct(','    // ── runtime evidence')],imports='import com.lifecyclebot.engine.PipelineHealthCollector\n')
    # Complete production decide is copied verbatim, together with every risk rule it invokes.
    decide=cut(risk,'    fun decide(i: Inputs): Decision {','    /**\n     * V5.0.8169 — the explicit floor')
    if decide not in (out/'LiveRiskPolicy7807.kt').read_text():
        raise ValueError('Complete production decide body was not preserved')
    print('Actual decide SHA256',hashlib.sha256(decide.encode()).hexdigest(),flush=True)
    for name in ['CanonicalLaneIdentity6506','SizingNetEdge8153','LiveSizingTruth8136','LiveSizeTarget8094','DeskMandate9336','EvidenceMaturity7277','BalanceStake9725']:
     put(name,read('engine/truth/'+name+'.kt'))
    k=read('engine/truth/Kelly8365.kt')
    obj('Kelly8365',[cut(k,'    const val KELLY_FRACTION_8365 =','    /** Pure: [factors] combined')])
    lc=read('engine/truth/LiveConfidence8296.kt')
    obj('LiveConfidence8296',[*(const(lc,n) for n in ['WINDOW_8296','MIN_RECENT_N_8296','LOSS_STREAK_8296','RECENT_FLOOR_8296','RECENT_GROWTH_MAX_8296']),
     re.search(r'(?m)^    data class Recent8296[^\n]+',lc)[0]+'\n',
     cut(lc,'    fun losing8296(','    /**\n     * Pure: the compounding share')])
    mp=read('engine/truth/MinPromotion8188.kt')
    obj('MinPromotion8188',[cut(mp,'    const val REFUSED_LOSS_BUDGET_8188 =','    /** V5.0.8319 — the refusals'),
     const(mp,'UNMEASURED_EXPLORATION_SLOT_8316'),
     cut(mp,'    fun doctrineBudgetSol8236(','    /** The verified live drawdown')])
    fm=read('engine/truth/FieldManual7715.kt')
    base=manual_extract(fm).rsplit('}',1)[0]
    base=base.replace('package com.lifecyclebot.engine.truth','package com.lifecyclebot.engine.truth\nimport com.lifecyclebot.engine.PipelineHealthCollector')
    base+=''.join(const(fm,n) for n in ['MAX_IMPACT_ROUND_TRIP_PCT_7715','BASE_ROUND_TRIP_COST_PCT_7715','SLIPPAGE_ALLOWANCE_PCT_7715'])
    base+=cut(fm,'    const val STOP_COST_MULT_8392 =','    /**\n     * V5.0.9336')
    base+=cut(fm,'    fun roundTripCostPct7766(','    /**\n     * §8.1 position size')
    base+=cut(fm,'    private val SIZING_STOP_FLOOR_9338:','    /**\n     * §8.1 risk-from-the-stop')+'\n}\n'
    put('FieldManual7715',base)
    cl=read('engine/CostLanding8169.kt')
    obj('CostLanding8169',[cut(cl,'    const val MAX_FIXED_SHARE_PCT_8169 =','    // ── drawdown basis')],pkg='com.lifecyclebot.engine')
    con=read('engine/truth/LiveConcentrationDoctrine7697.kt')
    obj('LiveConcentrationDoctrine7697',[const(con,'MAX_SHARE_7697'), const(con,'LIVE_SLOT_LIMIT_7728'),const(con,'FIXED_ROUND_TRIP_COST_SOL_7731'),
     cut(con,'    @Suppress("UNUSED_PARAMETER")','    /**\n     * Target size of one live position')],imports='import com.lifecyclebot.engine.PipelineHealthCollector\n')
    put('ForwardLabelCost',read('engine/truth/ForwardLabelCost.kt'))
    ss=read('v3/sizing/SmartSizerV3.kt')
    obj('SmartSizerV3',[*(const(ss,n,8) for n in ['LIVE_ROUTABLE_MIN_USD_7127','LIVE_FLOOR_ABSOLUTE_MIN_SOL_7127','LIVE_FLOOR_CEILING_SOL_7127','LIVE_FLOOR_MAX_WALLET_SHARE_7127','MAX_CONCENTRATION_SHARE_7218','MIN_ROUTABLE_CAPACITY_7218','SINGLE_ROUTABLE_POSITION_SHARE_7399']),
     cut(ss,'        data class RoutablePreflight7224(','        /**\n         * V5.0.7218'),
     cut(ss,'        private fun routableMinSol7951(','        /** V5.0.7399')],pkg='com.lifecyclebot.v3.sizing')
    eu=read('engine/truth/EconomicUnitInvariant7061.kt')
    obj('EconomicUnitInvariant7061',[const(eu,'MIN_SOL_USD'),cut(eu,'    fun usdToSol(','    /**\n     * V5.0.8418')])
    obj('NetEdge8030',[const(read('engine/truth/NetEdge8030.kt'),'NET_BUFFER_PCT')])

    # Service inputs and diagnostics only. The selector, risk, fee and promotion decisions above are production code.
    put('Services', '''package com.lifecyclebot.engine
    // Controlled fixture inputs. No service startup, wallet access, RPC or sending.
    object PipelineHealthCollector { fun labelInc(s: String) {} }
    object ForensicLogger { fun lifecycle(a: String,b: String) {} }
    object BotService { object status { val walletSol = 0.166820613 } }
    object WalletManager { val lastKnownSolPrice = 57.87 }
    object CostMeter8151 { fun roundTripFixedSol8151() = 0.0005 }
    // Diagnostic-only sinks; no value below feeds a sizing decision.
    object MinimumWalls9499 { fun all(a:Double,b:Double,c:Double,d:Boolean,e:Double,f:Double) = "fixture" }
    object TicketExec8304 { val floorFailures9499 = mutableListOf<String>() }
    ''')
    put('ServiceTruth', '''package com.lifecyclebot.engine.truth
    // No free exploration slot or active curve is invented. Tests provide admission/depth explicitly.
    object LaneScoreAdmission7308 { fun runnerSlotFreeNow(l:String) = false }
    object CurveReserves7951 { fun realSolIfActive8046(m:String,n:Long):Double? = null }
    object CostLedger7962 { fun laneCostPct7962(l:String) = 3.2111701072495613 }
    object LiveSpendReserveAuthority7255 { const val RESERVE_SOL=0.006 }
    object CapitalThroughput7951 { fun costFloorOrderSol7951() = 0.05 }
    // V5.0.9517 — no fixed-cost read in this fixture, so SmartSizerV3's route minimum takes its pre-9517 path; the 9507
    // cases pass their minimum explicitly. SmallStake9517's own arithmetic is Aate9517SmallStakeTest's.
    object SmallStake9517 { fun wallNow9517() = Double.NaN }
    // These retired refusal lookups feed telemetry8370 only in the complete decide body.
    object SmallStake8370 { fun telemetry8370(s:String?) {} }
    object EntryEconomics8329 {
     fun promotionReasonRefusal8329(m:String,l:String,s:Double,e:Double):String? = null
     fun kellyRefusal8365(s:Double,e:Double,r:String?):String? = null
    }
    ''')
    put('ServiceCortex', '''package com.lifecyclebot.engine.cortex
    object StopLearner8040 { fun learnedStop8040(l:String):Double? = null }
    ''')

    cp=os.pathsep.join(str(deps/n) for n in ['kotlin-stdlib-1.9.24.jar','annotations-13.0.jar','junit-4.13.2.jar','hamcrest-core-1.3.jar'])
    tests=[apk_dir/'app/src/test/kotlin/com/lifecyclebot/engine'/(n+'.kt') for n in ('Aate9507ExecutableFloorTest','Aate9725BalanceStakeTest')]
    subprocess.run(['java','-Xmx768m','-cp',str(deps/'*'),'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-jvm-target','17','-no-stdlib','-no-reflect','-nowarn','-classpath',cp,'-d',str(out/'risk.jar'),*[str(p) for p in generated],*[str(t) for t in tests]],check=True)
    subprocess.run(['java','-cp',str(out/'risk.jar')+os.pathsep+cp,'org.junit.runner.JUnitCore',*['com.lifecyclebot.engine.'+t.stem for t in tests]],cwd=apk_dir/'app',check=True)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--deps-dir", type=Path, default=Path(os.environ.get(
        "CORTEX_JVM_DEPENDENCIES", "/tmp/aate-cortex-jvm-dependencies-1.9.24")))
    parser.add_argument("--output-dir", type=Path,
                        help="Keep generated fixture sources and risk.jar in this directory")
    args = parser.parse_args()
    deps = args.deps_dir.resolve()
    for name in ("kotlin-compiler-embeddable-1.9.24.jar", "kotlin-stdlib-1.9.24.jar",
                 "annotations-13.0.jar", "junit-4.13.2.jar", "hamcrest-core-1.3.jar"):
        if not (deps / name).is_file():
            raise SystemExit(f"Missing {name}; run cortex-jvm dependency setup or pass --deps-dir")
    apk_dir = SCRIPT_DIR.parent
    if args.output_dir is not None:
        out = args.output_dir.resolve()
        out.mkdir(parents=True, exist_ok=True)
        run(apk_dir, deps, out)
    else:
        with tempfile.TemporaryDirectory(prefix="aate-executable-floor-9507-") as temporary:
            run(apk_dir, deps, Path(temporary))


if __name__ == "__main__":
    main()
