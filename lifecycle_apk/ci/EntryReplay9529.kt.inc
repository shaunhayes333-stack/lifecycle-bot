package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState

// No future labels, balances or outcomes are present in this program's inputs.
// Calls the actual final Kotlin transformations on the same observations in each arm.
object EntryReplay9529 {
    @JvmStatic fun main(args: Array<String>) {
        val seen = hashSetOf<String>()
        System.`in`.bufferedReader().lineSequence().forEach { line ->
            val f = line.split('\t')
            require(f.size == 9 && seen.add(f[0]))
            val id = f[0]
            val lane = f[1]
            val basis = f[2]
            val mandate = f[3].toDouble()
            val run = f[4].toDouble()
            val room = f[5].toDouble()
            val cost = f[6].toDouble()
            val margin = f[7].toDouble()
            val left = f[8].toDoubleOrNull()
            require(listOf(mandate,run,room,cost,margin).all { it.isFinite() && it >= 0.0 })
            require(margin >= 1.0 && (left == null || left.isFinite() && left >= 0.0))
            val ts = TokenState("test"+id)
            val launch = basis == "LAUNCH"
            val sample = if (basis=="STRATEGY") 50 else 0
            val hour = when (basis) {
                "LAUNCH", "STRATEGY", "UNKNOWN", "FALLING" -> null
                "H1" -> 11.0
                "OBSERVED", "CAPPED" -> mandate + 1.0
                else -> error(basis)
            }
            val down = basis == "FALLING"
            require((basis == "OBSERVED") == (left != null))
            // OBSERVED isolates the consumed-move step. Printed inputs are rounded. Do not
            // reconstruct a missing candle history or pretend the rounded output is unrounded.
            val ref = AcceptedStrategyMove9512.expected8153(mandate,null,false,hour,sample,18.0,2.0,cost,launch,
                if(down) -6.0 else hour,down,launch,run,room)
            val a = left ?: ref.expectedGrossPct
            SpentBoundary9527.reset()
            SpentBoundary9527.margin = margin
            val b0=if (left!=null) InstalledStrategyMove9526.Move8153(left,"MANDATE",false,mandate)
                else InstalledStrategyMove9526.expected8153(mandate,null,false,hour,sample,18.0,2.0,cost,launch,
                    if(down) -6.0 else hour,down,launch,run,room)
            val b=InstalledNetEdge9526.spentCutGraded9526(ts,lane,"fixture",cost,b0,run to room,100L)
            val p0=if (left!=null) ParentMove.Move8153(left,"MANDATE",false,mandate)
                else ParentMove.expected8153(mandate,null,false,hour,sample,18.0,2.0,cost,launch,
                    if(down) -6.0 else hour,down,launch,run,room)
            val p=ParentNet.spentCutGraded9526(ts,lane,"fixture",cost,p0,run to room,100L)
            val c0=if (left!=null) StrategyMove8153.Move8153(left,"MANDATE",false,mandate)
                else StrategyMove8153.expected8153(mandate,null,false,hour,sample,18.0,2.0,cost,launch,
                    if(down) -6.0 else hour,down,launch,run,room)
            val c=NetEdge8030.spentCutGraded9526(ts,lane,"fixture",cost,c0,run to room,100L)
            val refPass = AcceptedNetEdge9512.entryClears8030(a,cost,margin)
            val bPass = InstalledNetEdge9526.entryClears8030(b.expectedGrossPct,cost,margin)
            val parentPass = ParentNet.entryClears8030(p.expectedGrossPct,cost,margin)
            val cPass = NetEdge8030.entryClears8030(c.expectedGrossPct,cost,margin)
            check((c.expectedGrossPct == a || (c.expectedGrossPct.isNaN() && a.isNaN())) &&
                (left != null || (c.basis == ref.basis && c.deferForHistory == ref.deferForHistory)) &&
                cPass == refPass) { "Changed reference economics on $id" }
            check(!cPass || parentPass) { "New untested entry on $id" }
            if (parentPass && !cPass) check(bPass && b.basis=="MANDATE_RUN_ADVISORY_9526" &&
                p.basis==b.basis && p.expectedGrossPct==b.expectedGrossPct) { "Unexplained lost entry on $id" }
            println(listOf(id,a,b.expectedGrossPct,p.expectedGrossPct,c.expectedGrossPct,
                refPass,bPass,parentPass,cPass,c.basis,c.deferForHistory).joinToString("\t"))
        }
        require(seen.isNotEmpty())
    }
}
