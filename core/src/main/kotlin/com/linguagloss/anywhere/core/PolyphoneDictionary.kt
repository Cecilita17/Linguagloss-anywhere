package com.linguagloss.anywhere.core

/**
 * Lecturas de palabras/frases con caracteres polífonos o de tono neutro, en pinyin
 * numérico (5 = neutro). Tienen prioridad (coincidencia más larga) sobre la lectura
 * por carácter. Cada entrada debe tener tantas sílabas como caracteres (lo verifica un test).
 */
internal object PolyphoneDictionary {
    val phrases: Map<String, List<String>> by lazy {
        RAW.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            .associate { line ->
                val parts = line.split(' ').filter { it.isNotEmpty() }
                parts.first() to parts.drop(1)
            }
    }
    val maxLength: Int by lazy { phrases.keys.maxOf { it.length } }

    /** Lectura por defecto de caracteres polífonos frecuentes (cuando ninguna frase/regla aplica). */
    val defaults: Map<Char, String> = mapOf(
        '了' to "le5", '的' to "de5", '地' to "di4", '得' to "de5", '着' to "zhe5", '还' to "hai2", '为' to "wei2",
        '会' to "hui4", '都' to "dou1", '好' to "hao3", '行' to "xing2", '长' to "chang2", '重' to "zhong4",
        '没' to "mei2", '什' to "shen2", '大' to "da4", '乐' to "le4", '间' to "jian1", '数' to "shu4",
        '假' to "jia3", '发' to "fa1", '觉' to "jue2", '干' to "gan4", '差' to "cha4", '传' to "chuan2",
        '倒' to "dao3", '空' to "kong1", '看' to "kan4", '种' to "zhong3", '切' to "qie1", '调' to "tiao2",
        '处' to "chu4", '只' to "zhi3", '便' to "bian4", '参' to "can1", '薄' to "bao2", '角' to "jiao3",
        '朝' to "chao2", '率' to "lv4", '称' to "cheng1", '当' to "dang1", '背' to "bei4", '更' to "geng4",
        '解' to "jie3", '铺' to "pu1", '弹' to "tan2", '载' to "zai4", '和' to "he2", '少' to "shao3",
        '中' to "zhong1", '么' to "me5", '吗' to "ma5", '吧' to "ba5", '呢' to "ne5", '啊' to "a5",
        '呀' to "ya5", '啦' to "la5", '嘛' to "ma5", '哪' to "na3", '几' to "ji3", '是' to "shi4",
        '不' to "bu4", '一' to "yi1", '给' to "gei3", '们' to "men5", '子' to "zi3", '吗' to "ma5",
    )

    private const val RAW = """
# --- tono neutro frecuente ---
朋友 peng2 you5
东西 dong1 xi5
觉得 jue2 de5
喜欢 xi3 huan5
知道 zhi1 dao5
时候 shi2 hou5
事情 shi4 qing5
先生 xian1 sheng5
漂亮 piao4 liang5
舒服 shu1 fu5
意思 yi4 si5
清楚 qing1 chu5
明白 ming2 bai5
告诉 gao4 su5
学生 xue2 sheng5
衣服 yi1 fu5
名字 ming2 zi5
孩子 hai2 zi5
妈妈 ma1 ma5
爸爸 ba4 ba5
哥哥 ge1 ge5
姐姐 jie3 jie5
弟弟 di4 di5
妹妹 mei4 mei5
谢谢 xie4 xie5
什么 shen2 me5
怎么 zen3 me5
这么 zhe4 me5
那么 na4 me5
多么 duo1 me5
我们 wo3 men5
你们 ni3 men5
他们 ta1 men5
她们 ta1 men5
咱们 zan2 men5
地方 di4 fang5
便宜 pian2 yi5
行李 xing2 li5
窗户 chuang1 hu5
晚上 wan3 shang5
早上 zao3 shang5
眼睛 yan3 jing5
头发 tou2 fa5
耳朵 er3 duo5
嘴巴 zui3 ba5
月亮 yue4 liang5
热闹 re4 nao5
暖和 nuan3 huo5
厉害 li4 hai5
故事 gu4 shi5
这个 zhe4 ge5
那个 na4 ge5
哪个 na3 ge5
一个 yi2 ge5
对不起 dui4 bu5 qi3
没关系 mei2 guan1 xi5
不客气 bu4 ke4 qi5
不好意思 bu4 hao3 yi4 si5
# --- 了 ---
了解 liao3 jie3
了不起 liao3 bu5 qi3
了得 liao3 de2
了结 liao3 jie2
了断 liao3 duan4
了然 liao3 ran2
一目了然 yi1 mu4 liao3 ran2
受不了 shou4 bu5 liao3
吃不了 chi1 bu5 liao3
来不了 lai2 bu5 liao3
去不了 qu4 bu5 liao3
做不了 zuo4 bu5 liao3
忘不了 wang4 bu5 liao3
离不了 li2 bu5 liao3
少不了 shao3 bu5 liao3
免不了 mian3 bu5 liao3
好不了 hao3 bu5 liao3
走不了 zou3 bu5 liao3
# --- 的 / 得 / 地 ---
的确 di2 que4
目的 mu4 di4
的士 di1 shi4
有的放矢 you3 di4 fang4 shi3
得到 de2 dao4
取得 qu3 de2
获得 huo4 de2
得分 de2 fen1
得出 de2 chu1
得以 de2 yi3
值得 zhi2 de2
不得 bu4 de2
只得 zhi3 de2
得罪 de2 zui4
得意 de2 yi4
得知 de2 zhi1
得奖 de2 jiang3
得失 de2 shi1
懂得 dong3 de5
记得 ji4 de5
晓得 xiao3 de5
显得 xian3 de5
认得 ren4 de5
舍得 she3 de5
省得 sheng3 de5
免得 mian3 de5
巴不得 ba1 bu5 de5
来得及 lai2 de5 ji2
得空 de2 kong4
得当 de2 dang4
# --- 行 / 长 / 重 / 好 / 都 ---
行业 hang2 ye4
银行 yin2 hang2
同行 tong2 hang2
行列 hang2 lie4
内行 nei4 hang2
外行 wai4 hang2
排行 pai2 hang2
行家 hang2 jia5
长大 zhang3 da4
成长 cheng2 zhang3
生长 sheng1 zhang3
长辈 zhang3 bei4
校长 xiao4 zhang3
市长 shi4 zhang3
班长 ban1 zhang3
队长 dui4 zhang3
部长 bu4 zhang3
家长 jia1 zhang3
增长 zeng1 zhang3
首长 shou3 zhang3
长得 zhang3 de5
长高 zhang3 gao1
长官 zhang3 guan1
厂长 chang3 zhang3
院长 yuan4 zhang3
组长 zu3 zhang3
年长 nian2 zhang3
长者 zhang3 zhe3
重新 chong2 xin1
重复 chong2 fu4
重来 chong2 lai2
重建 chong2 jian4
重启 chong2 qi3
重庆 chong2 qing4
重逢 chong2 feng2
重播 chong2 bo1
重做 chong2 zuo4
重写 chong2 xie3
重读 chong2 du2
重试 chong2 shi4
重叠 chong2 die2
重现 chong2 xian4
重组 chong2 zu3
重返 chong2 fan3
重生 chong2 sheng1
爱好 ai4 hao4
好奇 hao4 qi2
好学 hao4 xue2
好客 hao4 ke4
喜好 xi3 hao4
嗜好 shi4 hao4
好吃懒做 hao4 chi1 lan3 zuo4
好动 hao4 dong4
首都 shou3 du1
都市 du1 shi4
成都 cheng2 du1
京都 jing1 du1
都城 du1 cheng2
大都市 da4 du1 shi4
# --- 着 / 还 / 为 / 会 / 少 / 中 ---
睡着 shui4 zhao2
着急 zhao2 ji2
找着 zhao3 zhao2
猜着 cai1 zhao2
着火 zhao2 huo3
着凉 zhao2 liang2
着手 zhuo2 shou3
着重 zhuo2 zhong4
穿着 chuan1 zhuo2
着陆 zhuo2 lu4
着想 zhuo2 xiang3
着迷 zhao2 mi2
还钱 huan2 qian2
归还 gui1 huan2
还书 huan2 shu1
偿还 chang2 huan2
还给 huan2 gei3
还款 huan2 kuan3
还回 huan2 hui2
还原 huan2 yuan2
还手 huan2 shou3
还礼 huan2 li3
退还 tui4 huan2
还是 hai2 shi5
因为 yin1 wei4
为了 wei4 le5
为什么 wei4 shen2 me5
为何 wei4 he2
为此 wei4 ci3
为你 wei4 ni3
为我 wei4 wo3
为他 wei4 ta1
为她 wei4 ta1
为大家 wei4 da4 jia1
为着 wei4 zhe5
会计 kuai4 ji4
少年 shao4 nian2
少女 shao4 nv3
年少 nian2 shao4
少爷 shao4 ye5
少妇 shao4 fu4
老少 lao3 shao4
少儿 shao4 er2
中奖 zhong4 jiang3
中毒 zhong4 du2
中彩 zhong4 cai3
看中 kan4 zhong4
打中 da3 zhong4
命中 ming4 zhong4
中风 zhong4 feng1
中计 zhong4 ji4
猜中 cai1 zhong4
选中 xuan3 zhong4
击中 ji1 zhong4
中暑 zhong4 shu3
说中 shuo1 zhong4
射中 she4 zhong4
大夫 dai4 fu5
# --- 乐 / 间 / 数 / 假 / 发 / 觉 / 没 ---
音乐 yin1 yue4
乐队 yue4 dui4
乐器 yue4 qi4
乐曲 yue4 qu3
乐团 yue4 tuan2
乐谱 yue4 pu3
乐章 yue4 zhang1
乐坛 yue4 tan2
乐迷 yue4 mi2
间隔 jian4 ge2
间断 jian4 duan4
间接 jian4 jie1
离间 li2 jian4
间谍 jian4 die2
间或 jian4 huo4
数一数 shu3 yi1 shu3
数不清 shu3 bu5 qing1
数着 shu3 zhe5
数钱 shu3 qian2
数到 shu3 dao4
数落 shu3 luo5
数得着 shu3 de5 zhao2
假期 jia4 qi1
放假 fang4 jia4
请假 qing3 jia4
休假 xiu1 jia4
暑假 shu3 jia4
寒假 han2 jia4
假日 jia4 ri4
病假 bing4 jia4
假条 jia4 tiao2
年假 nian2 jia4
度假 du4 jia4
产假 chan3 jia4
理发 li3 fa4
发型 fa4 xing2
白发 bai2 fa4
黑发 hei1 fa4
假发 jia3 fa4
发廊 fa4 lang2
金发 jin1 fa4
长发 chang2 fa4
短发 duan3 fa4
毛发 mao2 fa4
睡觉 shui4 jiao4
午觉 wu3 jiao4
懒觉 lan3 jiao4
补觉 bu3 jiao4
一觉 yi2 jiao4
好觉 hao3 jiao4
淹没 yan1 mo4
没落 mo4 luo4
埋没 mai2 mo4
出没 chu1 mo4
没收 mo4 shou1
吞没 tun1 mo4
沉没 chen2 mo4
# --- 干 / 差 / 传 / 倒 / 空 / 看 / 种 / 切 ---
干净 gan1 jing4
干杯 gan1 bei1
饼干 bing3 gan1
干燥 gan1 zao4
干脆 gan1 cui4
干涉 gan1 she4
干扰 gan1 rao3
干预 gan1 yu4
干旱 gan1 han4
干果 gan1 guo3
干货 gan1 huo4
干洗 gan1 xi3
干枯 gan1 ku1
晒干 shai4 gan1
擦干 ca1 gan1
吹干 chui1 gan1
烘干 hong1 gan1
风干 feng1 gan1
干粮 gan1 liang2
干菜 gan1 cai4
差别 cha1 bie2
差异 cha1 yi4
时差 shi2 cha1
误差 wu4 cha1
差价 cha1 jia4
差距 cha1 ju4
温差 wen1 cha1
落差 luo4 cha1
差额 cha1 e2
出差 chu1 chai1
差事 chai1 shi5
参差 cen1 ci1
传记 zhuan4 ji4
自传 zi4 zhuan4
小传 xiao3 zhuan4
外传 wai4 zhuan4
倒是 dao4 shi4
倒水 dao4 shui3
倒茶 dao4 cha2
倒酒 dao4 jiu3
倒车 dao4 che1
倒数 dao4 shu3
倒过来 dao4 guo4 lai5
倒立 dao4 li4
倒退 dao4 tui4
倒影 dao4 ying3
倒映 dao4 ying4
倒置 dao4 zhi4
倒着 dao4 zhe5
倒掉 dao4 diao4
倒垃圾 dao4 la1 ji1
反倒 fan3 dao4
倒不如 dao4 bu4 ru2
有空 you3 kong4
没空 mei2 kong4
空闲 kong4 xian2
空白 kong4 bai2
抽空 chou1 kong4
空缺 kong4 que1
空位 kong4 wei4
填空 tian2 kong4
空地 kong4 di4
看守 kan1 shou3
看护 kan1 hu4
看管 kan1 guan3
看门 kan1 men2
看家 kan1 jia1
种树 zhong4 shu4
种花 zhong4 hua1
种菜 zhong4 cai4
种植 zhong4 zhi2
种地 zhong4 di4
种田 zhong4 tian2
种草 zhong4 cao3
种下 zhong4 xia4
耕种 geng1 zhong4
一切 yi2 qie4
亲切 qin1 qie4
密切 mi4 qie4
迫切 po4 qie4
切实 qie4 shi2
切身 qie4 shen1
恳切 ken3 qie4
贴切 tie1 qie4
急切 ji2 qie4
切合 qie4 he2
切记 qie4 ji4
# --- 调 / 处 / 薄 / 角 / 朝 / 率 / 称 / 当 / 背 / 更 / 和 / 弹 / 铺 / 载 ---
强调 qiang2 diao4
调查 diao4 cha2
调动 diao4 dong4
调度 diao4 du4
声调 sheng1 diao4
腔调 qiang1 diao4
曲调 qu3 diao4
音调 yin1 diao4
语调 yu3 diao4
单调 dan1 diao4
论调 lun4 diao4
基调 ji1 diao4
调子 diao4 zi5
调研 diao4 yan2
调换 diao4 huan4
调任 diao4 ren4
调职 diao4 zhi2
处理 chu3 li3
处于 chu3 yu2
相处 xiang1 chu3
处境 chu3 jing4
处罚 chu3 fa2
处方 chu3 fang1
处分 chu3 fen4
处置 chu3 zhi4
处事 chu3 shi4
共处 gong4 chu3
好处 hao3 chu5
人参 ren2 shen1
海参 hai3 shen1
薄弱 bo2 ruo4
淡薄 dan4 bo2
稀薄 xi1 bo2
薄荷 bo4 he5
单薄 dan1 bo2
薄情 bo2 qing2
刻薄 ke4 bo2
微薄 wei1 bo2
浅薄 qian3 bo2
角色 jue2 se4
主角 zhu3 jue2
配角 pei4 jue2
角逐 jue2 zhu2
口角 kou3 jue2
朝气 zhao1 qi4
今朝 jin1 zhao1
朝霞 zhao1 xia2
朝夕 zhao1 xi1
率领 shuai4 ling3
坦率 tan3 shuai4
草率 cao3 shuai4
轻率 qing1 shuai4
直率 zhi2 shuai4
率先 shuai4 xian1
对称 dui4 chen4
称职 chen4 zhi2
匀称 yun2 chen4
相称 xiang1 chen4
当作 dang4 zuo4
当成 dang4 cheng2
当真 dang4 zhen1
上当 shang4 dang4
适当 shi4 dang4
恰当 qia4 dang4
当天 dang4 tian1
当晚 dang4 wan3
当日 dang4 ri4
当铺 dang4 pu4
妥当 tuo3 dang4
稳当 wen3 dang5
不当 bu4 dang4
正当 zheng4 dang4
当做 dang4 zuo4
背包 bei1 bao1
背负 bei1 fu4
背黑锅 bei1 hei1 guo1
背起 bei1 qi3
背篓 bei1 lou3
更新 geng1 xin1
更换 geng1 huan4
更改 geng1 gai3
变更 bian4 geng1
更正 geng1 zheng4
更替 geng1 ti4
更衣 geng1 yi1
更迭 geng1 die2
打更 da3 geng1
更年期 geng1 nian2 qi1
半夜三更 ban4 ye4 san1 geng1
附和 fu4 he4
唱和 chang4 he4
应和 ying4 he4
和面 huo2 mian4
和泥 huo2 ni2
掺和 chan1 huo5
子弹 zi3 dan4
炸弹 zha4 dan4
弹药 dan4 yao4
导弹 dao3 dan4
弹壳 dan4 ke2
弹道 dan4 dao4
弹幕 dan4 mu4
炮弹 pao4 dan4
枪弹 qiang1 dan4
原子弹 yuan2 zi3 dan4
店铺 dian4 pu4
铺子 pu4 zi5
床铺 chuang2 pu4
药铺 yao4 pu4
商铺 shang1 pu4
铺位 pu4 wei4
铺面 pu4 mian4
千载 qian1 zai3
一年半载 yi4 nian2 ban4 zai3
什锦 shi2 jin3
什物 shi2 wu4
# --- números/fechas con 一 (no cambian de tono) ---
一月 yi1 yue4
一号 yi1 hao4
一楼 yi1 lou2
一层 yi1 ceng2
一年级 yi1 nian2 ji2
"""
}
