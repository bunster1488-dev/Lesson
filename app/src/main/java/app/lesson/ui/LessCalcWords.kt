package app.lesson.ui

import app.lesson.math.MathIssue
import app.lesson.math.MathResult
import app.lesson.math.MathRule
import app.lesson.math.MathStep

internal fun lessCalcAnswer(answer: String, w: Words): String = when (answer) {
    "True" -> w.t("True", "Верно", "Adevărat")
    "False" -> w.t("False", "Неверно", "Fals")
    else -> answer
}

internal fun lessCalcIssue(result: MathResult, w: Words): String = when (result.issue) {
    MathIssue.DIVISION_BY_ZERO -> w.t("Division by zero is undefined.", "Деление на ноль не определено.", "Împărțirea la zero este nedefinită.")
    MathIssue.ROOT_DOMAIN -> w.t("An even root of a negative number has no real value.", "Корень чётной степени из отрицательного числа не имеет действительного значения.", "Rădăcina de ordin par dintr-un număr negativ nu are valoare reală.")
    MathIssue.ZERO_POWER -> w.t("Zero to the power of zero is undefined here.", "Ноль в нулевой степени здесь не определён.", "Zero la puterea zero este nedefinit aici.")
    MathIssue.COMPLEXITY_LIMIT -> w.t("The problem exceeds the local limits for length or degree.", "Задача превышает локальные ограничения по длине или степени.", "Problema depășește limitele locale de lungime sau de grad.")
    MathIssue.UNSUPPORTED_POWER -> w.t("The local solver accepts integer exponents from −16 to 16.", "Локальный решатель принимает целые показатели от −16 до 16.", "Rezolvitorul local acceptă exponenți întregi între −16 și 16.")
    MathIssue.UNSUPPORTED_ROOT -> w.t("The local solver could not express this root exactly.", "Локальный решатель не смог выразить этот корень точно.", "Rezolvitorul local nu a putut exprima exact această rădăcină.")
    MathIssue.UNSUPPORTED_RADICALS -> w.t("The local solver could not combine these radicals exactly.", "Локальный решатель не смог точно преобразовать это сочетание корней.", "Rezolvitorul local nu a putut combina exact acești radicali.")
    MathIssue.UNSUPPORTED_EQUATION -> w.t("The local solver handles equations in one variable that reduce to degree two or less.", "Локальный решатель поддерживает уравнения с одной переменной, которые приводятся к степени не выше второй.", "Rezolvitorul local rezolvă ecuații cu o variabilă care se reduc la gradul doi sau mai mic.")
    MathIssue.UNSUPPORTED_INEQUALITY -> w.t("The local solver handles inequalities that reduce to a linear comparison in one variable.", "Локальный решатель поддерживает неравенства, которые сводятся к линейному сравнению с одной переменной.", "Rezolvitorul local rezolvă inecuații care se reduc la o comparație liniară cu o variabilă.")
    MathIssue.UNSUPPORTED_SYSTEM -> w.t("The local solver handles systems of two linear equations in two variables with constant denominators.", "Локальный решатель поддерживает системы из двух линейных уравнений с двумя переменными и постоянными знаменателями.", "Rezolvitorul local rezolvă sisteme de două ecuații liniare cu două variabile și numitori constanți.")
    MathIssue.VERIFICATION_FAILED -> w.t("The local solver could not verify this result.", "Локальный решатель не смог проверить результат.", "Rezolvitorul local nu a putut verifica rezultatul.")
    MathIssue.UNSUPPORTED_FORM -> w.t("This type of problem is outside the local solver's capabilities.", "Эта форма задачи не поддерживается локальным решателем.", "Acest tip de problemă depășește capacitățile rezolvitorului local.")
    MathIssue.INVALID_SYNTAX, null -> w.t("Check the numbers, operators, and parentheses.", "Проверьте числа, знаки и скобки.", "Verifică numerele, operatorii și parantezele.")
}

internal fun lessCalcRule(step: MathStep, w: Words, simple: Boolean): String =
    if (simple) simpleRule(step.rule, w) else when (step.rule) {
        MathRule.EXACT_ARITHMETIC -> w.t("Calculate with exact numbers and reduce any fractions.", "Вычисляем точно и сокращаем дроби.", "Calculează cu valori exacte și simplifică fracțiile.")
        MathRule.PERCENT -> w.t("Replace the percent with division by 100.", "Заменяем проценты делением на 100.", "Înlocuiește procentul prin împărțirea la 100.")
        MathRule.POWER -> w.t("Apply the integer exponent.", "Возводим число в указанную целую степень.", "Ridică numărul la puterea întreagă indicată.")
        MathRule.ROOT -> w.t("Take the real root and keep its exact value.", "Извлекаем действительный корень и сохраняем точное значение.", "Extrage rădăcina reală și păstrează valoarea exactă.")
        MathRule.DISTRIBUTE -> w.t("Distribute the multiplication across the terms inside the parentheses.", "Умножаем каждое слагаемое в скобках на множитель.", "Înmulțește fiecare termen din paranteză cu factorul din exterior.")
        MathRule.COMBINE_TERMS -> w.t("Add the coefficients of terms with the same variable powers.", "Складываем коэффициенты при одинаковых степенях переменных.", "Adună coeficienții termenilor cu aceleași puteri ale variabilelor.")
        MathRule.SIMPLIFY_SIDES -> w.t("Simplify each side of the equation separately.", "Упрощаем левую и правую части уравнения по отдельности.", "Simplifică separat fiecare membru al ecuației.")
        MathRule.FRACTION -> w.t("Combine or cancel factors and keep the denominator restrictions.", "Преобразуем или сокращаем дробь, сохраняя ограничения для знаменателя.", "Combină sau simplifică factorii și păstrează restricțiile numitorului.")
        MathRule.DOMAIN -> w.t("The divisor or base must be nonzero.", "Делитель или основание не должны равняться нулю.", "Divizorul sau baza trebuie să fie nenule.")
        MathRule.MOVE_TERMS -> w.t("Add or subtract the same terms on both sides.", "Прибавляем или вычитаем одинаковые слагаемые в обеих частях.", "Adaugă sau scade aceiași termeni din ambii membri.")
        MathRule.CLEAR_DENOMINATORS -> w.t("Multiply the equation by the denominators on the allowed domain.", "На допустимых значениях умножаем уравнение на знаменатели.", "Înmulțește ecuația cu numitorii pe domeniul admis.")
        MathRule.ISOLATE_VARIABLE -> w.t("Divide both sides by the coefficient of the variable.", "Делим обе части на коэффициент при переменной.", "Împarte ambii membri la coeficientul variabilei.")
        MathRule.REVERSE_INEQUALITY -> w.t("Divide both sides by the negative coefficient and reverse the inequality.", "Делим обе части на отрицательный коэффициент и меняем направление неравенства.", "Împarte ambii membri la coeficientul negativ și inversează semnul inecuației.")
        MathRule.DISCRIMINANT -> w.t("Calculate b² − 4ac. Its sign determines the number of real roots.", "Вычисляем b² − 4ac. Знак дискриминанта определяет число действительных корней.", "Calculează b² − 4ac. Semnul discriminantului determină numărul de rădăcini reale.")
        MathRule.QUADRATIC_FORMULA -> w.t("Apply the quadratic formula (−b ± √Δ) / (2a).", "Применяем формулу (−b ± √Δ) / (2a).", "Aplică formula (−b ± √Δ) / (2a).")
        MathRule.COMPLETE_SQUARE -> w.t("Divide by the leading coefficient and add the square of half the linear coefficient.", "Делим на старший коэффициент и прибавляем квадрат половины линейного коэффициента.", "Împarte la coeficientul principal și adaugă pătratul jumătății coeficientului liniar.")
        MathRule.TAKE_SQUARE_ROOTS -> w.t("Use both signs of the square root and isolate the variable.", "Берём оба знака квадратного корня и выражаем переменную.", "Folosește ambele semne ale rădăcinii pătrate și izolează variabila.")
        MathRule.ELIMINATE -> w.t("Multiply and subtract equations to cancel one variable.", "Умножаем и вычитаем уравнения, чтобы исключить одну переменную.", "Înmulțește și scade ecuațiile pentru a elimina o variabilă.")
        MathRule.SUBSTITUTE -> w.t("Substitute the known value into an equation to find the other variable.", "Подставляем известное значение в уравнение, чтобы найти вторую переменную.", "Înlocuiește valoarea cunoscută în ecuație pentru a afla cealaltă variabilă.")
        MathRule.CLASSIFY -> w.t("Use the remaining constant comparison to determine the solution set.", "По оставшемуся сравнению чисел определяем множество решений.", "Folosește comparația rămasă între constante pentru a stabili mulțimea soluțiilor.")
        MathRule.VERIFY -> w.t("Check the result against the original problem and its domain.", "Проверяем результат по исходной задаче и области допустимых значений.", "Verifică rezultatul în problema inițială și în domeniul ei.")
    }

private fun simpleRule(rule: MathRule, w: Words): String = when (rule) {
    MathRule.EXACT_ARITHMETIC -> w.t("Work out the numbers and simplify.", "Выполните действия и упростите ответ.", "Fă calculele și simplifică.")
    MathRule.PERCENT -> w.t("Percent means out of 100.", "Процент означает долю от ста.", "Procent înseamnă o parte din 100.")
    MathRule.POWER -> w.t("Start with the power.", "Начните со степени.", "Începe cu puterea.")
    MathRule.ROOT -> w.t("Find the number represented by the root.", "Найдите значение корня.", "Află valoarea rădăcinii.")
    MathRule.DISTRIBUTE -> w.t("Multiply out the parentheses.", "Раскройте скобки.", "Desfă parantezele.")
    MathRule.COMBINE_TERMS -> w.t("Put like terms together.", "Соберите подобные слагаемые.", "Grupează termenii asemenea.")
    MathRule.SIMPLIFY_SIDES -> w.t("Simplify each side separately.", "Упростите каждую часть по отдельности.", "Simplifică fiecare membru separat.")
    MathRule.FRACTION -> w.t("Simplify the fraction and check where it is defined.", "Упростите дробь и проверьте, где она определена.", "Simplifică fracția și verifică unde este definită.")
    MathRule.DOMAIN -> w.t("Check which values are allowed.", "Проверьте допустимые значения.", "Verifică ce valori sunt permise.")
    MathRule.MOVE_TERMS -> w.t("Add or subtract the same thing on both sides.", "Прибавьте или вычтите одно и то же в обеих частях.", "Adună sau scade același termen din ambii membri.")
    MathRule.CLEAR_DENOMINATORS -> w.t("Remove the denominators by multiplying both sides.", "Умножьте обе части, чтобы убрать знаменатели.", "Înmulțește ambii membri pentru a elimina numitorii.")
    MathRule.ISOLATE_VARIABLE -> w.t("Leave the unknown by itself.", "Оставьте неизвестное само по себе.", "Lasă necunoscuta singură.")
    MathRule.REVERSE_INEQUALITY -> w.t("Dividing by a negative number flips the sign.", "При делении на отрицательное число переверните знак.", "Când împarți la un număr negativ, inversează semnul.")
    MathRule.DISCRIMINANT -> w.t("The discriminant tells you how many real roots to expect.", "По дискриминанту узнайте число действительных корней.", "Discriminantul îți arată câte rădăcini reale există.")
    MathRule.QUADRATIC_FORMULA -> w.t("Use the quadratic formula to find the roots.", "Найдите корни по формуле квадратного уравнения.", "Folosește formula ecuației de gradul doi pentru a afla rădăcinile.")
    MathRule.COMPLETE_SQUARE -> w.t("Rewrite the variable terms as a square.", "Выделите полный квадрат.", "Scrie termenii cu variabilă sub forma unui pătrat.")
    MathRule.TAKE_SQUARE_ROOTS -> w.t("Try both the plus and minus root.", "Учтите корень со знаком плюс и минус.", "Ia în calcul rădăcina cu plus și cu minus.")
    MathRule.ELIMINATE -> w.t("Cancel one unknown by combining the equations.", "Сложите или вычтите уравнения, чтобы убрать одну неизвестную.", "Combină ecuațiile pentru a elimina o necunoscută.")
    MathRule.SUBSTITUTE -> w.t("Put the value you know into the other equation.", "Подставьте известное значение в другое уравнение.", "Înlocuiește valoarea cunoscută în cealaltă ecuație.")
    MathRule.CLASSIFY -> w.t("Decide which values satisfy the remaining comparison.", "Определите, какие значения подходят.", "Află ce valori satisfac comparația rămasă.")
    MathRule.VERIFY -> w.t("Try your result in the original problem.", "Подставьте результат в исходную задачу.", "Verifică rezultatul în problema inițială.")
}
