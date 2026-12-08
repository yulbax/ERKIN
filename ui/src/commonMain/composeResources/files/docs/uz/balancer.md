# Balanslovchi (butun guruh)

Guruh yoki obunada bir nechta server boʻlsa, ularning hammasini birdaniga yoqish mumkin: guruh oynasini oching va tepadagi «Butun guruh»ni tanlang. ERKIN guruh serverlarini daqiqada bir marta tekshiradi va trafikni faqat javob berayotganlari orqali yuboradi, bosh ekrandagi kartaning ostida esa nechtasi javob berayotgani koʻrinadi. Javob bermay qolgan server asosiy serverni almashtirmasdan va qayta ulanmasdan chetlab oʻtiladi.

Trafik serverlar oʻrtasida qanday boʻlinishi «Sozlamalar → Tarmoq → Balanslovchi (butun guruh)»da belgilanadi:

- **Saytlar boʻyicha** (standart) — har bir sayt doim bitta server orqali oʻtadi, turli saytlar — turli serverlar orqali. Sayt bitta IP’ni koʻradi, shuning uchun kirishlar, kapchalar va botlardan himoya buzilmaydi. Deyarli har doim mos keladi.
- **Navbat bilan** — har bir yangi ulanish keyingi serverga ketadi. Yuklama eng tekis boʻlinadi, lekin bitta sayt hatto bitta sahifa ichida ham turli IP’larni koʻradi. Banklar, Google, striminglar va botlardan himoyalangan xizmatlar qayta kirishni soʻrashi yoki kapcha koʻrsatishi mumkin.
- **Eng tez** — butun trafik oxirgi tekshiruvda eng kam kechikishga ega server orqali oʻtadi. ERKIN joriy server javob bermay qolganda yoki boshqasi 50 ms dan koʻproq tezroq boʻlganda boshqa serverga oʻtadi.
- **Tartib boʻyicha** — butun trafik guruh roʻyxatidagi birinchi javob berayotgan server orqali oʻtadi, qolganlari zaxirada kutadi. Asosiy va zaxira serverlar boʻlganda qulay: tartib «Qoʻlda» saralashda sudrab belgilanadi.

Rejimni VPN ulangan paytda ham oʻzgartirish mumkin: ulanish oʻzi qayta quriladi.

Oʻz serveri tanlangan ilovalar va qoidalar guruh orqali emas, oʻsha server orqali oʻtadi.
