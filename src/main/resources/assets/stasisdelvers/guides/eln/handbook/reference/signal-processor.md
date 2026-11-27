---
navigation:
  title: The Signal Processor Manual
  parent: reference.md
  position: 4
  icon: eln:signal_processor
item_ids:
  - eln:signal_processor
---

# The Signal Processor: Complete Manual

*Reference notes for [Sixty-Four Grains of Red Dust](../diary/07-signal-processor.md).*

## Hardware and pins

* **Pin layout** (coloured dots appear within 15 blocks):
  * **Front (Black dot):** Output (0–5 V signal driver, 0.1 A class).
  * **Right of front (Red dot):** Input `A`
  * **Back (Green dot):** Input `B`
  * **Left of front (Blue dot):** Input `C`
  * **Auto-connection:** An input pin (`A`, `B`, or `C`) only connects to adjacent Signal Cables when that capital letter appears in your valid formula.
* **Internal 0..1 scale:**
  * Every input (`A`, `B`, `C`) reads `U_in / 5`, clamped to `[0, 1]` (`0 V = 0.0`, `2.5 V = 0.5`, `5 V = 1.0`).
  * Output is clamped to `[0, 1]` and scaled back to `0..5 V`. `NaN` (e.g. `0/0`) outputs **0 V**; `+Infinity` clamps to **5 V**.
* **Tick rate:** Evaluates at **20 Hz** (`Δt = 0.05 s`). All time constants, integrals, and derivatives are in **seconds**.

> **Picture to come:** Close-up of the Signal Processor GUI showing the 64-character "Output voltage formula" text field containing `rs(A>0.8,A<0.6)`, the green status line reading "5 Redstone(s) required", and 5 Redstone Dust in the component slot.

## Syntax rules and parser quirks

* **Max length:** **64 characters**. Press **Enter** or click outside the field to commit.
* **Case-sensitive:** `A`, `B`, `C`, `daytime`, and all function names must match exact case (`pi` and `PI` both give π ≈ 3.14159).
* **Spaces:** Stripped automatically, except between letters/numbers (`A B` becomes invalid `AB`).
* **Explicit multiplication:** `2A` or `2(A+B)` is invalid; write `2*A`, `2*(A+B)`.
* **No negative exponents:** `1.5e2` works, but `1e-3` splits at `-`; write `0.001`.
* **Two-argument `min` / `max`:** Nest for three inputs: `min(min(A,B),C)`.
* **Omitted operators:** No `>=`, `<=`, `==`, `!=`, `sqrt`, or power operator (use `pow(x,0.5)` for square roots).
* **Complexity limit:** Very long chains of operators can hit an internal parser complexity budget even under 64 characters.
* **Resetting memory:** Committing a *changed* formula resets all stateful memory (`rs`, `integrate`, `pid`, `rc`, `ramp`) to `0` (add or remove a trailing space to force a reset on identical text). Removing Redstone Dust pauses evaluation without resetting state.

## Operator precedence and quirks

Evaluated from **Level 1 (tightest)** to **Level 5 (loosest)**, left-to-right within each level:

| Precedence | Operators | Behaviour |
| :--- | :--- | :--- |
| **1 (Tightest)** | `func(...)`, `( )` | Brackets cost **0 Redstone**—use them freely. |
| **2** | `-x`, `!x`, `*`, `/` | `!x` is arithmetic `1 - x` (e.g. `!0.3 = 0.7`). |
| **3** | `+`, `-` | Addition and subtraction. |
| **4** | `>`, `<` | Strict comparison; returns `1` or `0`. |
| **5 (Loosest)** | `=`, `^`, `&`, `\|` | All four share the same precedence, evaluated left-to-right. |

Non-obvious logic rules:

* **`&` and `|` have equal precedence:** `A|B&C` parses as `(A|B)&C`; always bracket `&` terms: `A|(B&C)`. Both short-circuit.
* **`^` is logical XOR**, not exponentiation (use `pow(a,b)` for powers).
* **`=` is logical XNOR**, not numeric equality: it compares `(A>0.5)` against `(B>0.5)`, so `0.6=0.9` returns `1`.
* **Logic threshold:** Logic operators and `if()` treat `> 0.5` (`> 2.5 V`) as true. The sole exception is `rs()`, which triggers at **`> 0.6`** (`> 3 V`).

## Functions and redstone cost

The processor's Redstone Dust slot must hold at least the sum of operator and function costs (max **64**). It is held as a deposit, not consumed.

**Built-in variables (cost 0):** `A`, `B`, `C`, `pi` / `PI`, and `daytime` (fraction of the day: `0` sunrise, `0.25` noon, `0.5` sunset, `0.75` midnight). Numbers and brackets `( )` also cost **0**.

| Syntax | Cost | Computation and State Rules |
| :--- | :--- | :--- |
| `+`, `-`, `*`, `/`, `-x`, `!x` | **1** each | Arithmetic (`!x` computes `1 - x`). |
| `>`, `<`, `=`, `^`, `&`, `\|` | **1** each | Comparisons and logic (return `0` or `1`; `&` and `\|` short-circuit). |
| `abs(a)` | **1** | Absolute value. |
| `min(a,b)`, `max(a,b)` | **2** each | Smaller or larger of two values. |
| `sin(a)`, `cos(a)`, `asin(a)`, `acos(a)` | **2** each | Trigonometry in **radians** (`asin`/`acos` outside `[-1,1]` yield `NaN` → 0 V). |
| `pow(a,b)` | **2** | `a` to the power `b`. |
| `if(c,t,e)` | **2** | Returns `t` if `c > 0.5`, else `e` (only the taken branch is evaluated). |
| `ramp(T)` | **3** | **[Stateful]** Sawtooth rising `0 → 1` over `T` seconds, then resetting to `0`. |
| `derivate(x)` | **3** | **[Stateful]** Rate of change `dx/dt` in units per second (spikes `20 × Δx` on step jumps). |
| `rc(tau,x)` | **3** | **[Stateful]** Low-pass filter; **time constant `tau` (s) first, signal `x` second**. Reaches ~63% of a step after `tau` seconds. |
| `rs(reset,set)` | **3** | **[Stateful]** SR latch; **`reset` first, `set` second**. Triggers above **`0.6`** (3 V); reset wins if both are high. Keep outside untaken `if()` or short-circuited branches so it updates every tick. |
| `integrate(x,r)` | **4** | **[Stateful]** Running integral of `x dt` (`+ x × 0.05` per tick); held at `0` while `r > 0.5`. Unbounded. |
| `integrate(x,min,max)` | **4** | **[Stateful]** Clamped running integral between `min` and `max` (no reset pin). |
| `scale(x,in0,in1,out0,out1)` | **5** | Linear map from `[in0, in1]` to `[out0, out1]` (unclamped). |
| `batteryCharge(u)` | **8** | Maps normalised battery voltage ratio `u = U / U_nominal` to state of charge `0..1` (`0.90 → 0.10`, `1.00 → 0.31`, `1.05 → 1.00`). |
| `pid(target,meas,P,I,D)` | **12** | **[Stateful]** PID controller on `error = target - meas`. Integral accumulator clamps to `0..1`. Updates every tick even inside untaken `if()`. |
| `pid(target,meas,P,I,D,min,max)` | **14** | **[Stateful]** Same as above, with final output clamped to `[min, max]`. |

## Examples

* **Hysteresis latch (`rs()` reset-first):** `rs(A>0.8,A<0.6)` *(5 Redstone)* — resets to 0 V when `A` rises past 0.8 (4 V), sets to 5 V when `A` falls below 0.6 (3 V).
* **Night-time switch (`daytime`):** `daytime>0.5` *(1 Redstone)* — outputs 5 V from sunset to sunrise.
* **Battery charge input (`batteryCharge(u)`):** `batteryCharge()` expects `u = U / U_nominal` rather than raw `0..1` probe voltage; map your voltage probe's window into `U / U_nominal` (for instance `scale(A,0,1,0.8,1.2)` for a probe spanning 80%–120% of nominal voltage).

---

[Reference index](../reference.md) · [Back to the contents](../index.md)
