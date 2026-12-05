grammar AisFilter;

filter: filterExpression EOF;

// Alternatives are listed from tightest to loosest binding: 'not' binds tighter than 'and',
// which binds tighter than 'or'.
filterExpression
    : '(' filterExpression ')'                                  #parens
    | NOT filterExpression                                      #not
    | MSGID compareTo INT                                       #msgid
    | MMSI compareTo INT                                        #mmsi
    | MSGID (in|notin) intSet                                   #msgidInList
    | MMSI (in|notin) intSet                                    #mmsiInList
    | (SOG|COG) compareTo (INT|FLOAT)                           #sogCog
    | (LAT|LNG) compareTo (INT|FLOAT)                           #latLng
    | (IMO|MID|TYPE) compareTo INT                              #vesselNumber
    | (IMO|MID|TYPE) (in|notin) intSet                          #vesselNumberInList
    | (NAME|CALLSIGN|DESTINATION) (eq|neq) STRING               #vesselText
    | (NAME|CALLSIGN|DESTINATION) (like|notlike) STRING         #vesselTextLike
    | (NAME|CALLSIGN|DESTINATION) (in|notin) stringSet          #vesselTextInList
    | left=filterExpression AND right=filterExpression          #and
    | left=filterExpression OR right=filterExpression           #or
    ;

compareTo : neq|eq|gt|gte|lte|lt ;

neq : '!=';
eq : '=';
gt : '>';
gte : '>=';
lte : '<=';
lt : '<';

in : 'in'|'IN' ;
notin : 'not in'|'NOT IN'| NOT in ;
like : LIKE ;
notlike : NOT LIKE ;

intSet    : intList | namedList ;
stringSet : stringList | namedList ;

intList    : '('? INT (',' INT)* ')'? ;   // the parentheses have always been optional
stringList : '(' STRING (',' STRING)* ')' ;
namedList  : LIST '(' (ID|STRING) ')' ;

AND     : '&' | 'and' | 'AND' ;
OR      : '|' | 'or' | 'OR' ;
NOT     : '!' | 'not' | 'NOT' ;
LIKE    : 'like' | 'LIKE' ;
LIST    : 'list' | 'LIST' ;
INT     : '-'? [0-9]+;
FLOAT   : '-'? [0-9]* '.' [0-9]+ ;
STRING  : '\'' (~['\\] | '\\' .)* '\'' | '"' (~["\\] | '\\' .)* '"' ;
WS      : [ \n\r\t]+ -> skip ; // toss out whitespace

MSGID : 'msgid';
MMSI: 'mmsi';
SOG: 'sog';
COG: 'cog';
LAT: 'lat';
LNG: 'lng';
IMO: 'imo';
MID: 'mid';
TYPE: 'type';
NAME: 'name';
CALLSIGN: 'callsign';
DESTINATION: 'destination';

// The name of a list, as in list(eu-sanctioned). Last, so that the words above win.
ID      : [a-zA-Z_] [a-zA-Z0-9_.\-]* ;
