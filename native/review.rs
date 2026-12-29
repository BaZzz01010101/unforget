use tinyasr::{Models, Transcription};

// Re-decode the same PCM with one small phrase set. All buffers are owned by the caller.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn uf_review(
    model: *const Models, pcm: *const f32, samples: usize,
    kind: i32, out: *mut u8, capacity: usize,
) -> usize {
    if model.is_null() || pcm.is_null() || out.is_null() || samples == 0 || samples > 960_000 {
        return 0;
    }
    let language = if kind == 5 { "en" } else { "ru" };
    // SAFETY: the serial voice worker holds the model and both buffers throughout this call.
    let Ok(mut pass) = Transcription::new(unsafe { &*model }, language, 4) else { return 0 };
    match kind {
        1 => pass.set_context_phrases(&[
            "в половине первого", "в половине второго", "в половине третьего", "в половине четвёртого",
            "в половине пятого", "в половине шестого", "в половине седьмого", "в половине восьмого",
            "в половине девятого", "в половине десятого", "в половине одиннадцатого", "в половине двенадцатого",
            "в полпервого", "в полвторого", "в полтретьего", "в полчетвёртого",
            "в полпятого", "в полшестого", "в полседьмого", "в полвосьмого",
            "в полдевятого", "в полдесятого", "в полодиннадцатого", "в полдвенадцатого",
            "без четверти", "без двадцати", "без десяти", "без пяти",
        ], 4.0),
        2 => pass.set_context_phrases(&[
            "без четверти", "без двадцати", "без десяти", "без пяти", "без пятнадцати",
        ], 5.0),
        3 => pass.set_context_phrases(&[
            "за четверть часа", "через четверть часа", "за полчаса", "за полтора часа",
            "на четверть часа", "на полчаса", "пять минут", "десять минут", "пятнадцать минут",
            "двадцать минут", "двадцать пять минут", "тридцать минут", "тридцать пять минут",
            "сорок минут", "сорок пять минут", "пятьдесят минут", "пятьдесят пять минут",
        ], 3.0),
        4 => pass.set_context_phrases(&["без десяти", "без двадцати"], 6.0),
        5 => {
            let hours = ["one", "two", "three", "four", "five", "six", "seven", "eight",
                         "nine", "ten", "eleven", "twelve"];
            let mut hints = Vec::new();
            for prefix in ["half past", "quarter past", "quarter to"] {
                for hour in hours {
                    hints.push(format!("at {prefix} {hour}"));
                }
            }
            pass.set_context_phrases(&hints.iter().map(String::as_str).collect::<Vec<_>>(), 4.4);
        }
        // The minute is usually preserved when the recognizer loses the ordinal hour.
        // Bias the two adjacent fragments without guessing a specific hour.
        6 | 101..=129 => {
            let ordinals = ["первого", "второго", "третьего", "четвёртого", "пятого", "шестого",
                            "седьмого", "восьмого", "девятого", "десятого", "одиннадцатого", "двенадцатого"];
            let numbers = ["", "одну", "две", "три", "четыре", "пять", "шесть", "семь", "восемь", "девять",
                           "десять", "одиннадцать", "двенадцать", "тринадцать", "четырнадцать", "пятнадцать",
                           "шестнадцать", "семнадцать", "восемнадцать", "девятнадцать", "двадцать",
                           "двадцать одну", "двадцать две", "двадцать три", "двадцать четыре",
                           "двадцать пять", "двадцать шесть", "двадцать семь", "двадцать восемь", "двадцать девять"];
            let mut hints = Vec::new();
            let unit = match kind {
                101 | 121 => "минуту",
                102..=104 | 122..=124 => "минуты",
                115 => "четверть",
                _ => "минут",
            };
            if kind == 115 {
                hints.push("в четверть".to_string());
            } else if kind != 6 {
                hints.push(format!("в {} {unit}", numbers[(kind - 100) as usize]));
            }
            for hour in ordinals {
                hints.push(format!("{unit} {hour}"));
            }
            pass.set_context_phrases(&hints.iter().map(String::as_str).collect::<Vec<_>>(), 3.0);
        }
        _ => return 0,
    }
    pass.push(unsafe { std::slice::from_raw_parts(pcm, samples) });
    pass.finish();
    let mut text = String::new();
    for word in pass.flatten() {
        if !text.is_empty() && !word.join { text.push(' '); }
        text.push_str(&word.text);
    }
    if text.len() > capacity { return 0; }
    unsafe { std::ptr::copy_nonoverlapping(text.as_ptr(), out, text.len()) };
    text.len()
}
