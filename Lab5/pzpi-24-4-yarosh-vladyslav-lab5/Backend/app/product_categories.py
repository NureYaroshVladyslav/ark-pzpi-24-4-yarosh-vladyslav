"""Stable catalog category codes and Ukrainian display names."""
from typing import Literal, get_args

ProductCategory = Literal[
    'vegetables', 'fruit', 'meat', 'fish', 'dairy', 'grain',
    'bakery', 'drinks', 'sweets', 'other',
]
DEFAULT_PRODUCT_CATEGORY = 'other'
CATEGORY_LABELS = {
    'vegetables': 'Овочі та зелень',
    'fruit': 'Фрукти та ягоди',
    'meat': "М’ясо та птиця",
    'fish': 'Риба та морепродукти',
    'dairy': 'Молочні продукти',
    'grain': 'Крупи та макаронні вироби',
    'bakery': 'Хлібобулочні вироби',
    'drinks': 'Напої',
    'sweets': 'Солодощі',
    'other': 'Інше',
}
CATEGORY_CHECK = 'category IN (' + ', '.join(repr(code) for code in get_args(ProductCategory)) + ')'
