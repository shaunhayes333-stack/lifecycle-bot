V5.0.9275 (DATA_MAP section 381) — why the live trades lost, and the launch edge.

Run from the research scratch folder that holds run13/all.pkl (launch-hour exports, ci/floor_seed_join_9271.py's loader) and
run16/rows.pkl (edge-research rows joined to the paths):
1. live.py, trades.py — every live journal, trade by trade (exit reason, hold, MFE/MAE on the path, the coin after the exit).
2. mat.py — dense 10 s matrices from each decision (entry 10 s after it).
3. grid.py — exit grid on the lanes' passed coins, halves by time (sim.py).
4. feat.py — decision-time features (age, price, flow, LaunchFacts8840 creator history and snipers); model.py — what sorts them.
5. sim2.py — the doctrine, the launch rider, the sliding lock and the evidence exit on the same coins.
