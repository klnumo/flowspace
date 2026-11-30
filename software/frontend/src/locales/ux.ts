import type { Dictionary } from '../i18n'

/** Beginner-friendly hints: onboarding card, help dialog, confirmations and clearer errors. */
const ux: Dictionary = {
  // Errors (api.ts)
  'Нет связи с сервером. Проверьте интернет и что backend запущен, затем нажмите «Обновить».': { kk: 'Серверге қосыла алмадық. Интернетті және backend іске қосылғанын тексеріп, «Жаңарту» түймесін басыңыз.', en: 'Cannot reach the server. Check your internet and that the backend is running, then press “Refresh”.' },
  'Сессия истекла или данные для входа неверны. Подключитесь заново.': { kk: 'Сессия аяқталды немесе кіру деректері қате. Қайта қосылыңыз.', en: 'Your session expired or the credentials are wrong. Connect again.' },
  'Не найдено. Проверьте введённый идентификатор или обновите страницу.': { kk: 'Табылмады. Енгізілген идентификаторды тексеріңіз немесе бетті жаңартыңыз.', en: 'Not found. Check the identifier you entered or refresh the page.' },
  'Действие уже выполнено или данные изменились. Обновите страницу и попробуйте снова.': { kk: 'Әрекет орындалып қойған немесе деректер өзгерді. Бетті жаңартып, қайталаңыз.', en: 'The action was already done or the data changed. Refresh the page and try again.' },
  'Ошибка на сервере. Подождите минуту и повторите; если не помогает — сообщите администратору.': { kk: 'Серверде қате. Бір минут күтіп, қайталаңыз; көмектеспесе әкімшіге хабарлаңыз.', en: 'Server error. Wait a minute and retry; if it persists, tell the administrator.' },

  // Confirmations and status
  'Отключиться от API? Несохранённая схема в редакторе останется, но придётся войти заново.': { kk: 'API-ден ажырау керек пе? Редактордағы сақталмаған сызба қалады, бірақ қайта кіру керек болады.', en: 'Disconnect from the API? The unsaved diagram stays in the editor, but you will have to sign in again.' },
  'Процесс «{key}» уже опубликован. Будет создана новая версия; запущенные ранее процессы продолжат работу по старой. Продолжить?': { kk: '«{key}» процесі бұрын жарияланған. Жаңа нұсқа жасалады; бұрын іске қосылған процестер ескі нұсқамен жалғасады. Жалғастыру керек пе?', en: 'Process “{key}” is already published. A new version will be created; processes started earlier keep running on the old one. Continue?' },
  'Опубликовано: «{name}», версия {version}': { kk: 'Жарияланды: «{name}», {version}-нұсқа', en: 'Published: “{name}”, version {version}' },
  'Процесс «{name}» опубликован, версия {version}. Теперь его можно запустить в разделе «Процессы».': { kk: '«{name}» процесі жарияланды, {version}-нұсқа. Енді оны «Процестер» бөлімінде іске қосуға болады.', en: 'Process “{name}” is published, version {version}. You can now start it in the “Processes” section.' },
  'правки после этого не опубликованы': { kk: 'содан кейінгі өзгерістер жарияланбаған', en: 'later edits are not published' },
  'Сбросить диаграмму? Текущая схема в редакторе будет потеряна.': { kk: 'Диаграмманы тастау керек пе? Редактордағы ағымдағы сызба жоғалады.', en: 'Reset the diagram? The current diagram in the editor will be lost.' },
  'Сначала подключитесь к API': { kk: 'Алдымен API-ге қосылыңыз', en: 'Connect to the API first' },

  // Field hints and empty states
  'Ваша метка запуска, например номер заявки. Помогает найти запуск позже. Можно оставить пустым.': { kk: 'Іске қосудың өз белгісі, мысалы өтінім нөмірі. Кейін табуға көмектеседі. Бос қалдыруға болады.', en: 'Your own label for this run, such as a request number. Helps you find it later. Can be left empty.' },
  'Понятное имя, которое увидят пользователи в каталоге': { kk: 'Пайдаланушылар каталогта көретін түсінікті атау', en: 'A readable name users will see in the catalogue' },
  'Заполните поля и нажмите «Подтвердить выполнение». Если пишет, что задача не ваша, вернитесь в «Мои задачи» и нажмите «Взять себе».': { kk: 'Өрістерді толтырып, «Орындауды растау» түймесін басыңыз. Тапсырма сіздікі емес десе, «Менің тапсырмаларыма» оралып, «Өзіме алу» түймесін басыңыз.', en: 'Fill in the fields and press “Confirm completion”. If it says the task is not yours, go back to “My tasks” and press “Take it”.' },
  'ID показывается после запуска процесса и в списке «Мои задачи» (строка «Экземпляр»).': { kk: 'ID процесс іске қосылғаннан кейін және «Менің тапсырмаларым» тізімінде («Дана» жолы) көрсетіледі.', en: 'The ID is shown after a process starts and in “My tasks” (the “Instance” line).' },
  'Взять ID из моих задач': { kk: 'ID-ді тапсырмаларымнан алу', en: 'Get an ID from my tasks' },

  // Onboarding
  'С чего начать': { kk: 'Неден бастау керек', en: 'Where to start' },
  'Пять шагов от идеи до выполненной задачи. Идите по порядку.': { kk: 'Идеядан орындалған тапсырмаға дейінгі бес қадам. Ретімен жүріңіз.', en: 'Five steps from an idea to a completed task. Go in order.' },
  'Скрыть подсказку': { kk: 'Кеңесті жасыру', en: 'Hide this hint' },
  'Показать подсказку «С чего начать»': { kk: '«Неден бастау керек» кеңесін көрсету', en: 'Show the “Where to start” hint' },
  'готово': { kk: 'дайын', en: 'done' },
  'Подключитесь': { kk: 'Қосылыңыз', en: 'Connect' },
  'Нажмите «Подключиться» и войдите. Без входа данные не загрузятся.': { kk: '«Қосылу» түймесін басып, кіріңіз. Кірмесеңіз деректер жүктелмейді.', en: 'Press “Connect” and sign in. Without signing in no data will load.' },
  'Создайте процесс': { kk: 'Процесс құрыңыз', en: 'Create a process' },
  'Опишите процесс словами (его нарисует AI) или выберите готовый шаблон в редакторе.': { kk: 'Процесті сөзбен сипаттаңыз (оны AI сызады) немесе редактордан дайын үлгіні таңдаңыз.', en: 'Describe the process in words (AI will draw it) or pick a ready template in the editor.' },
  'Открыть редактор': { kk: 'Редакторды ашу', en: 'Open the editor' },
  'Опубликуйте': { kk: 'Жариялаңыз', en: 'Publish' },
  'В конце страницы редактора введите название и нажмите «Опубликовать». Пока вы этого не сделали, процесс нельзя запустить.': { kk: 'Редактор бетінің соңында атауды енгізіп, «Жариялау» түймесін басыңыз. Жарияламайынша процесті іске қосу мүмкін емес.', en: 'At the bottom of the editor page enter a name and press “Publish”. Until then the process cannot be started.' },
  'Перейти к публикации': { kk: 'Жариялауға өту', en: 'Go to publishing' },
  'Запустите': { kk: 'Іске қосыңыз', en: 'Start it' },
  'Откройте «Процессы» и нажмите «Запустить» рядом с нужным процессом.': { kk: '«Процестер» бөлімін ашып, қажетті процестің жанындағы «Іске қосу» түймесін басыңыз.', en: 'Open “Processes” and press “Start” next to the process you need.' },
  'Открыть каталог': { kk: 'Каталогты ашу', en: 'Open the catalogue' },
  'Выполните задачу': { kk: 'Тапсырманы орындаңыз', en: 'Complete the task' },
  'Задача появится в «Моих задачах». Нажмите «Взять себе» (если есть), затем «Открыть задачу» и «Подтвердить выполнение».': { kk: 'Тапсырма «Менің тапсырмаларымда» пайда болады. «Өзіме алу» (бар болса), содан кейін «Тапсырманы ашу» және «Орындауды растау» түймелерін басыңыз.', en: 'The task appears in “My tasks”. Press “Take it” (if shown), then “Open task” and “Confirm completion”.' },

  // Help dialog
  'Как пользоваться': { kk: 'Қалай пайдалану керек', en: 'How to use it' },
  'Что значат слова': { kk: 'Сөздер нені білдіреді', en: 'What the words mean' },
  'Схема из шагов: кто и что делает по порядку. Например, «Согласование заявки».': { kk: 'Қадамдар сызбасы: кім және не істейді. Мысалы, «Өтінімді келісу».', en: 'A diagram of steps: who does what, in order. For example, “Request approval”.' },
  'Публикация': { kk: 'Жариялау', en: 'Publishing' },
  'Сохранение схемы на сервере. После неё процесс можно запускать. Каждая публикация создаёт новую версию.': { kk: 'Сызбаны серверде сақтау. Содан кейін процесті іске қосуға болады. Әр жариялау жаңа нұсқа жасайды.', en: 'Saving the diagram on the server. After it the process can be started. Every publish creates a new version.' },
  'Один запуск процесса. У каждого запуска свой идентификатор (ID).': { kk: 'Процестің бір рет іске қосылуы. Әр іске қосудың өз идентификаторы (ID) бар.', en: 'One run of a process. Every run has its own identifier (ID).' },
  'Задача': { kk: 'Тапсырма', en: 'Task' },
  'Шаг процесса, который должен сделать человек. Задачи лежат в «Моих задачах».': { kk: 'Адам орындауы тиіс процесс қадамы. Тапсырмалар «Менің тапсырмаларымда» тұрады.', en: 'A process step a person must do. Tasks are in “My tasks”.' },
  'Ваша метка запуска, например номер заявки REQ-001. Нужна, чтобы потом легче найти запуск. Можно не заполнять.': { kk: 'Іске қосудың өз белгісі, мысалы REQ-001 өтінім нөмірі. Кейін табуды жеңілдетеді. Толтырмауға болады.', en: 'Your label for a run, such as request number REQ-001. Makes it easier to find later. Optional.' },
  'Время, за которое задачу надо выполнить. Просроченные задачи подсвечиваются красным.': { kk: 'Тапсырманы орындау керек уақыт. Мерзімі өткен тапсырмалар қызылмен белгіленеді.', en: 'The time within which a task must be done. Overdue tasks are highlighted in red.' },
  'Ваша организация в системе. Вы видите только её процессы.': { kk: 'Жүйедегі сіздің ұйымыңыз. Тек оның процестерін көресіз.', en: 'Your organisation in the system. You only see its processes.' },
}

export default ux
