---
navigation:
  title: The Signal Processor Manual
  parent: reference.md
  position: 8
  icon: eln:signal_processor
item_ids:
  - eln:signal_processor
---

# The Signal Processor: Complete Manual

*Reference notes for [A Handful of Chips](../diary/07-signal-processor.md).*

Tidied up for the bench. When a control loop starts hunting or a heater locks on, check the pin caps first and the chip count second.

## Hardware and pins

* **Mounting:** Wall or floor; needs no power supply.
* **Pin layout**, facing the output edge:
  * **Front, plain brass terminal:** Output. Drives 0–5 V signals to relays, valves, lamp supplies, and probes.
  * **Right, red cap:** Input `A`.
  * **Back, blue cap:** Input `B`.
  * **Left, green cap:** Input `C`.
  * **Always connected:** All three inputs connect to adjacent Signal Cables whether your program reads them or not.
  * **Field-bus pin:** Sits beside the output. Use `bus.<dye>` to read or write a bus channel; see [the RS485 bus](rs485-elevator.md#the-bus).
* **The 0..1 voltage scale:**
  * Each input reads `voltage / 5 V`, clamped to `0..1`. So 2.5 V is `0.5`, 1 V is `0.2`, and 4 V is `0.8`.
  * An unconnected input reads `0`, unless a line with a plain number sets a default, such as `A = 0.5`.
  * The program's last value is clamped to `0..1` and multiplied by 5 V at the output. `NaN` outputs 0 V.
* **Screen and checks:**
  * Right-click to open the multi-line editor, an 80×25 view holding up to 40 lines and 4096 characters.
  * Type your program and click **Save**. The **Save** button stays red while you have unsaved edits.
  * A Quick reference pane sits beside the editor; click any entry to insert it. A live graph traces `A`, `B`, `C`, and output, and standing close shows a tiny graph on the block itself.
  * Touch the output with a Multimeter for `Uout` and `Iout`.
* **Execution step:** Runs on the electrical sub-steps, several times per game tick. All time constants, ramps, integrals, and derivatives work in seconds.
* **Quick bench test:** Place the block, right-click it, and drop 1 Cheap Chip into the lower-left **Chips** slot. Wire a lever or signal source into `A` on the right, and wire the output to a lamp supply's signal input or read it with a Multimeter. Type `A > 0.5`, or `!A` for an inverter, check that the status turns green with `1 Cheap Chip(s) required`, and click **Save**. Flip the input: the output switches between 5 V and 0 V and the graph moves. To test without wiring, enter `A = 0.8` on line 1 and `A > 0.5` on line 2.

> **Picture to come:** Close-up of the Signal Processor editor showing `rs(A<0.6, A>0.8)` on line 1, the green status line reading `2 Cheap Chip(s) required`, and 2 Cheap Chips in the Chips slot.

## Syntax rules and parser quirks

* **Editor limits:** Up to **40 lines** and **4096 characters**.
* **Program structure:** Put one statement per line or separate statements with `;`. Define named values with `name = expr`. The last line produces the output. Start comments with `#`.
* **Defaults:** A plain-number assignment such as `A = 0.5` sets the value an input uses when nothing is wired to it.
* **Reusing values:** Naming a calculation on its own line pays its operator cost once, even if you use that name many times below.
* **Case-sensitive:** `A`, `B`, `C`, `daytime`, and all function names such as `min`, `rs`, `pid`, and `batteryCharge` must match case. Both `pi` and `PI` work.
* **No implicit multiplication:** `2A` and `2(A+B)` are invalid. Always write `*`, as in `2*A` and `2*(A+B)`.
* **No negative scientific exponents:** `1e-3` is invalid. Write decimals out in full, such as `0.001`.
* **Two-argument `min` and `max`:** `min(A,B,C)` is invalid. Nest calls instead: `min(min(A,B),C)`.
* **Single `=` only defines:** A single `=` inside an expression is invalid. Use `==` and `!=` to compare numbers.
* **No `sqrt`:** Use `x^0.5` or `pow(x,0.5)`.
* **Resetting state:** Every click of **Save** recompiles the program and resets all stateful functions back to zero.
* **Parser limits:** Nesting depth is capped at **100** and total size at **2000 tokens**.

## Operator precedence and quirks

Operators bind from tightest at the top to loosest at the bottom.

| Precedence | Operators | Behaviour |
| :--- | :--- | :--- |
| **1, tightest** | `func(...)`, `( )` | Brackets cost 0. Use them whenever a line looks cramped. |
| **2** | `^` | Power, right-associative: `2^3^2` means `2^(3^2)`. |
| **3** | `-x` | Unary minus. |
| **4** | `*`, `/` | Multiplication and division. |
| **5** | `+`, `-` | Addition and subtraction. |
| **6** | `>`, `<`, `>=`, `<=`, `==`, `!=` | Comparisons. Return `1` or `0`. |
| **7** | `!` | Boolean NOT. Binds looser than comparisons. |
| **8** | `&` | Boolean AND. Binds tighter than `\|`. |
| **9, loosest** | `\|` | Boolean OR. |

Non-obvious logic rules:

* **Comparisons bind tighter than `!`:** `!A>0.5` means `!(A>0.5)`, not `(!A)>0.5`.
* **`!` is boolean NOT, not `1 - x`:** `!a` returns `1` when `a <= 0.5` and `0` when `a > 0.5`. So `!0.3` gives `1`, which outputs 5 V. For arithmetic inversion, write `1-x`.
* **No XOR or XNOR:** `^` is exponentiation, and `=` only defines names or defaults.
* **Equality tolerance:** `==` and `!=` treat two values as equal when they are within **0.01** of each other.
* **Logic threshold:** `&`, `|`, `!`, `if`, `rs`, and `integrate` reset all treat any value **above `0.5`**, over 2.5 V, as on. Logic operators return `1` or `0`.
* **Stateful stepping:** Every stateful function updates on every electrical sub-step, even if it sits inside an `if` branch that was not taken.

## Functions and chip cost

Fit chips into the lower-left **Chips** slot. It holds up to **64 Cheap Chips**, or up to **8 Advanced Chips** worth 8 Cheap Chips each. Each Cheap Chip pays for **4 operator cost points**:

`chips required = ceil(total operator cost / 4)`

The status line reads `N Cheap Chip(s) required` in green when enough chips are fitted, and red when you are short. Short of chips, the output drops to **0 V**. Chips are never used up.

**Built-in variables (cost 0):** `A`, `B`, `C`, `pi` / `PI`, and `daytime` (fraction of the day, `(ticks mod 24000) / 23999`: `0` sunrise, `0.25` noon, `0.5` sunset, `0.75` midnight). Numbers, names, and brackets also cost **0**.

| Syntax | Cost | Behaviour and State Rules |
| :--- | :--- | :--- |
| `+`, `-`, `*`, `/`, `-x` | **1** | Basic arithmetic. |
| `!x` | **1** | Boolean NOT. Returns `1` when `x <= 0.5`, else `0`. |
| `>`, `<`, `>=`, `<=`, `==`, `!=` | **1** | Comparisons returning `1` or `0`. `==` and `!=` compare within `0.01`. |
| `&`, `\|` | **1** | Boolean AND and OR. Inputs above `0.5` count as on; returns `1` or `0`. |
| `abs(a)` | **1** | Absolute value of `a`. |
| `min(a,b)`, `max(a,b)` | **2** | Smaller or larger of two values. |
| `sin(a)`, `cos(a)`, `asin(a)`, `acos(a)` | **2** | Trig in radians. `asin` and `acos` outside `-1..1` produce `NaN`, which outputs 0 V. |
| `pow(a,b)`, `a^b` | **2** | `a` to the power `b`. |
| `if(c,t,e)` | **2** | Returns `t` when `c > 0.5`, else `e`. Stateful calls inside either branch still step every sub-step. |
| `ramp(T)` | **3** | **Stateful.** Rises linearly from `0` to `1` over `T` seconds, then repeats from `0`. |
| `derivate(x)` | **3** | **Stateful.** Rate of change per second. First step outputs `0`. Smooth noisy signals with `rc` first. |
| `rs(set,reset)` | **3** | **Stateful.** SR latch, **set first, reset second**. Both trigger above `0.5`. If both are on, **reset wins** and outputs `0`. |
| `rc(x,tau)` | **3** | **Stateful.** Low-pass smoothing filter, **signal `x` first, time constant `tau` in seconds second**. |
| `integrate(x,reset)` | **4** | **Stateful.** Adds `x` per second. Held at `0` while `reset > 0.5`. |
| `integrate(x,lo,hi)` | **4** | **Stateful.** Adds `x` per second, clamped to `lo..hi`. |
| `scale(x,in0,in1,out0,out1)` | **5** | Maps `x` linearly from `in0..in1` onto `out0..out1`. Not clamped internally. |
| `batteryCharge(u)` | **8** | Converts battery voltage ratio `u = U / U_nominal` into state of charge `0..1`. |
| `pid(target,meas,P,I,D)` | **12** | **Stateful.** PID controller on `target - meas`. Integral is clamped to `0..1`. |
| `pid(target,meas,P,I,D,lo,hi)` | **14** | **Stateful.** Same controller, with both its integral and its output clamped to `lo..hi`. |

## Examples

* **Hysteresis latch (`rs()` set-first):** `rs(A<0.6, A>0.8)` *(2 Cheap Chips)*: sets to 5 V when `A` falls below `0.6` (3 V), resets to 0 V when `A` rises past `0.8` (4 V).
* **Night-time switch (`daytime`):** `daytime>0.5` *(1 Cheap Chip)*: outputs 5 V from sunset to sunrise.
* **Battery charge input (`batteryCharge(u)`):** `batteryCharge()` expects `u = U / U_nominal`, not the raw `0..1` probe reading. Map the probe's window into that ratio: for a voltage probe spanning 80%–120% of nominal, `batteryCharge(0.8+0.4*A)`.

---

[Reference index](../reference.md) · [Back to the contents](../index.md)
