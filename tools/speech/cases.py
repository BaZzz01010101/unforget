"""Independent spoken examples. Keys follow the app's six-column dictation format."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def case(text, title, day, time, alerts="", repeat="ONCE"):
    return "|".join([text, title, day, str(time), str(alerts), repeat])


def english():
    tasks = ["call the bank", "water the plants", "check the oven", "pick up the tickets",
             "buy milk", "send the report", "take a break", "book a table", "walk the dog",
             "pay the rent", "check the mail", "call my sister", "order dinner"]
    hours = "twelve one two three four five six seven eight nine ten eleven twelve".split()
    minutes = {0: "", 5: "oh five", 10: "ten", 15: "fifteen", 20: "twenty",
               25: "twenty five", 27: "twenty seven", 30: "thirty", 35: "thirty five",
               40: "forty", 45: "forty five", 50: "fifty", 55: "fifty five"}
    for h in range(24):
        hour = hours[h % 12]
        for m, words in minutes.items():
            task = tasks[(h + m * 3) % len(tasks)]
            period = "a.m." if h < 12 else "p.m."
            clock = " ".join(x for x in (hour, words, period) if x)
            yield "digital", case(f"{task} tomorrow at {clock}", task, "+1", f"{h:02}:{m:02}")
        if 6 <= h <= 22:
            when = "morning" if h < 12 else "afternoon" if h < 17 else "evening"
            for m, prefix in [(15, "quarter past"), (30, "half past"), (45, "quarter to")]:
                task = tasks[(h + m) % len(tasks)]
                target = hours[(h + (m == 45)) % 12]
                yield "fraction", case(f"tomorrow at {prefix} {target} in the {when} {task}",
                                       task, "+1", f"{h:02}:{m:02}")

    durations = [(1, "one minute"), (2, "two minutes"), (3, "three minutes"), (5, "five minutes"),
                 (10, "ten minutes"), (12, "twelve minutes"), (15, "fifteen minutes"),
                 (20, "twenty minutes"), (25, "twenty five minutes"), (27, "twenty seven minutes"),
                 (30, "half an hour"), (35, "thirty five minutes"), (45, "forty five minutes"),
                 (60, "an hour"), (75, "one hour and fifteen minutes"), (90, "an hour and a half"),
                 (120, "two hours"), (180, "three hours"), (720, "twelve hours")]
    for n, duration in durations:
        task = tasks[n % len(tasks)]
        yield "timer", case(f"set a timer for {duration}", "", "timer", n)
        yield "offset", case(f"remind me to {task} in {duration}", task, "minutes", n)
        yield "alert", case(f"{task} tomorrow at noon notify me {duration} before", task, "+1", "12:00", n)
        yield "from-now", case(f"{duration} from now {task}", task, "minutes", n)
        if duration.endswith(" minutes"):
            yield "short-timer", case(f"start a {duration[:-1]} timer", "", "timer", n)

    days = ["first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth",
            "ninth", "tenth", "eleventh", "twelfth", "thirteenth", "fourteenth", "fifteenth",
            "sixteenth", "seventeenth", "eighteenth", "nineteenth", "twentieth",
            "twenty first", "twenty second", "twenty third", "twenty fourth", "twenty fifth",
            "twenty sixth", "twenty seventh", "twenty eighth", "twenty ninth", "thirtieth", "thirty first"]
    months = "January February March April May June July August September October November December".split()
    for i, day in enumerate(days, 1):
        month = (i - 1) % 12 + 1
        task = tasks[i % len(tasks)]
        key = f"{month:02}-{i:02}"
        yield "calendar", case(f"on {months[month-1]} {day} at ten in the morning {task}",
                               task, key, "10:00")
        yield "british-date", case(f"{task} on the {day} of {months[month-1]} at noon", task, key, "12:00")
    for i, day in enumerate("Monday Tuesday Wednesday Thursday Friday Saturday Sunday".split()):
        task = tasks[i]
        yield "weekday", case(f"{task} on {day} at six in the evening", task, day.upper(), "18:00")
        yield "weekly", case(f"every {day} at ten in the morning {task}", task, day.upper(), "10:00", "", "WEEKS")
        yield "two-alerts", case(f"{task} on {day} at noon remind me an hour before and ten minutes before",
                                 task, day.upper(), "12:00", "10,60")
    for n, phrase in enumerate(["every day", "every other day", "every three days", "every four days"], 1):
        for i in range(5):
            task = tasks[n + i]
            yield "daily", case(f"{task} {phrase} at {hours[i + 7]} in the morning", task, "+0",
                                f"{i+7:02}:00", "", "DAYS" if n == 1 else f"DAYS:{n}")
    for i, task in enumerate(tasks):
        yield "after-tomorrow", case(f"the day after tomorrow at {hours[i]} p.m. {task}", task,
                                     "+2", f"{12+i%12:02}:00")
        yield "o-clock", case(f"{task} tomorrow at {hours[i]} o'clock in the evening", task,
                              "+1", f"{12+i%12:02}:00") if 5 <= i <= 11 else case(
            f"{task} tomorrow at midnight", task, "+1", "00:00")


def russian():
    original = ROOT / "app/src/main/res/raw/corpus_ru.txt"
    for line in original.read_text(encoding="utf-8").splitlines():
        yield "phone-prompts", line
    tasks = ["позвонить маме", "сдать отчёт", "полить цветы", "купить молоко", "выключить духовку",
             "выгулять собаку", "собрать вещи", "забрать заказ", "записаться к врачу",
             "проверить почту", "заказать такси", "отправить письмо", "погулять с детьми"]
    hours = ("ноль один два три четыре пять шесть семь восемь девять десять одиннадцать двенадцать "
             "тринадцать четырнадцать пятнадцать шестнадцать семнадцать восемнадцать девятнадцать "
             "двадцать").split() + ["двадцать один", "двадцать два", "двадцать три"]
    ordinal = ("первого второго третьего четвёртого пятого шестого седьмого восьмого девятого "
               "десятого одиннадцатого двенадцатого").split()
    minutes = {5: "ноль пять", 10: "десять", 15: "пятнадцать", 20: "двадцать",
               25: "двадцать пять", 27: "двадцать семь", 30: "тридцать", 35: "тридцать пять",
               40: "сорок", 45: "сорок пять", 50: "пятьдесят", 55: "пятьдесят пять"}
    for h in range(24):
        for m, words in minutes.items():
            task = tasks[(h + m * 3) % len(tasks)]
            yield "digital", case(f"{task} завтра в {hours[h]} {words}", task, "+1", f"{h:02}:{m:02}")
        if not 6 <= h <= 22:
            continue
        period = "утра" if h < 12 else "дня" if h < 17 else "вечера"
        for m, words in [(5, "пять минут"), (15, "четверть"), (20, "двадцать минут"),
                         (27, "двадцать семь минут"), (30, "половине")]:
            task = tasks[(m + h) % len(tasks)]
            yield "past", case(f"завтра в {words} {ordinal[h % 12]} {period} {task}",
                               task, "+1", f"{h:02}:{m:02}")
        for m, words in [(35, "двадцати пяти"), (40, "двадцати"), (45, "четверти"),
                         (50, "десяти"), (55, "пяти")]:
            task = tasks[(m + h) % len(tasks)]
            target = "час" if h == 12 else hours[h % 12 + 1]
            yield "before", case(f"{task} послезавтра без {words} {target} {period}",
                                 task, "+2", f"{h:02}:{m:02}")
    for n, duration in [(1, "одну минуту"), (2, "две минуты"), (5, "пять минут"), (10, "десять минут"),
                        (15, "четверть часа"), (20, "двадцать минут"), (23, "двадцать три минуты"),
                        (27, "двадцать семь минут"), (30, "полчаса"), (45, "сорок пять минут"),
                        (60, "час"), (75, "час и пятнадцать минут"), (90, "полтора часа"),
                        (120, "два часа"), (150, "два с половиной часа"), (720, "двенадцать часов")]:
        task = tasks[n % len(tasks)]
        yield "timer", case(f"поставь таймер на {duration}", "", "timer", n)
        yield "offset", case(f"через {duration} {task}", task, "minutes", n)
        yield "alert", case(f"завтра в полдень {task} предупредить за {duration}", task, "+1", "12:00", n)
        yield "short-timer", case(f"засеки {duration}", "", "timer", n)
        yield "two-alerts", case(f"{task} завтра в три часа дня напомни накануне в девять вечера и за {duration}",
                                 task, "+1", "15:00", ",".join(sorted([str(n), "1@21:00"])))


def extended(language):
    path = Path(__file__).with_name(f"extra_{language}.txt")
    for line in path.read_text(encoding="utf-8").splitlines():
        yield "extended", line
    if language == "ru":
        for h, hour, period in [(7, "семь", "утра"), (9, "девять", "утра"), (14, "два", "дня"),
                                (17, "пять", "вечера"), (20, "восемь", "вечера")]:
            for m, words in [(5, "ноль пять"), (10, "десять"), (15, "пятнадцать"), (20, "двадцать"),
                             (25, "двадцать пять"), (27, "двадцать семь"), (30, "тридцать")]:
                yield "control", case(f"завтра в {hour} {words} {period} выйти из дома",
                                      "выйти из дома", "+1", f"{h:02}:{m:02}")
    if language == "en":
        for h, hour, period in [(7, "seven", "morning"), (9, "nine", "morning"),
                                (14, "two", "afternoon"), (18, "six", "evening"), (21, "nine", "evening")]:
            for m, words in [(15, "fifteen"), (30, "thirty"), (45, "forty five"), (55, "fifty five")]:
                yield "control", case(f"tomorrow at {hour} {words} in the {period} call home",
                                      "call home", "+1", f"{h:02}:{m:02}")


def challenge(language):
    """New wording and speakers for the last, blind run."""
    for h in range(7, 22):
        if language == "ru":
            hours = "час два три четыре пять шесть семь восемь девять десять одиннадцать двенадцать".split()
            ordinal = ("первого второго третьего четвёртого пятого шестого седьмого восьмого девятого "
                       "десятого одиннадцатого двенадцатого").split()
            period = "утра" if h < 12 else "дня" if h < 17 else "вечера"
            title = ["открыть окно", "позвонить дедушке", "поставить чайник"][h % 3]
            for m, words in [(35, "двадцати пяти"), (40, "двадцати"), (45, "четверти"),
                             (50, "десяти"), (55, "пяти")]:
                yield "until", case(f"завтра без {words} {hours[h % 12]} {period} {title}",
                                    title, "+1", f"{h:02}:{m:02}")
            for m, words in [(15, "четверть"), (27, "двадцать семь минут"), (30, "половине")]:
                yield "ordinal", case(f"{title} завтра в {words} {ordinal[h % 12]} {period}",
                                      title, "+1", f"{h:02}:{m:02}")
            for m, words in [(20, "двадцать"), (35, "тридцать пять"), (45, "сорок пять")]:
                yield "direct", case(f"послезавтра в {hours[(h-1) % 12]} {words} {period} {title}",
                                     title, "+2", f"{h:02}:{m:02}")
        elif language == "en":
            hours = "twelve one two three four five six seven eight nine ten eleven".split()
            period = "morning" if h < 12 else "afternoon" if h < 17 else "evening"
            title = ["open the window", "call my brother", "order a taxi"][h % 3]
            for m, words in [(15, "quarter past"), (30, "half past"), (45, "quarter to")]:
                hour = hours[(h + (m == 45)) % 12]
                yield "fraction", case(f"{title} tomorrow at {words} {hour} in the {period}",
                                       title, "+1", f"{h:02}:{m:02}")
            for m, words in [(15, "fifteen"), (30, "thirty"), (45, "forty five")]:
                yield "direct", case(f"{title} tomorrow at {hours[h % 12]} {words} in the {period}",
                                     title, "+1", f"{h:02}:{m:02}")


LANGUAGES = {"en": english, "ru": russian}
HOLDOUT = {"en": {"from-now", "short-timer", "british-date", "o-clock", "two-alerts", "after-tomorrow"},
           "ru": {"two-alerts", "short-timer", "before"}}
